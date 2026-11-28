import os
import sys
import time
import hmac
import wave
import hashlib
import threading
from datetime import datetime
from pathlib import Path
from typing import Optional, Dict, Any, List

import numpy as np
import requests
import soundcard as sc

# ==============================================================================
# CONFIGURATION (Matches Bridge Server v2.4 API Credentials)
# ==============================================================================
WEBSITE_URL = os.getenv("BRIDGE_WEBSITE_URL", "https://yourwebsite.com").rstrip("/")
API_KEY = os.getenv("BRIDGE_API_KEY", "brg_live_your_generated_key_here")
API_SECRET = os.getenv("BRIDGE_API_SECRET", "sec_your_generated_secret_here")

RECORDINGS_DIR = Path("./call_recordings")
SAMPLE_RATE = 44100        # Standard Windows WASAPI rate to prevent Bluetooth HFP mismatch
BLOCK_SIZE = 2048          # Audio frames per buffer chunk
POLL_INTERVAL_SEC = 1.5    # How often PC checks website for active IN_CALL state
MAX_CALL_SECONDS = 3600    # Safety cap (1 hour) to prevent runaway disk usage


def validate_config() -> None:
    """Validates required API credentials before starting the background service."""
    if not WEBSITE_URL.startswith(("http://", "https://")):
        raise ValueError("Invalid BRIDGE_WEBSITE_URL. Must start with http:// or https://")
    if not API_KEY or "your_generated_key" in API_KEY:
        raise ValueError("Please set your actual BRIDGE_API_KEY from the mobile app.")
    if not API_SECRET or "your_generated_secret" in API_SECRET:
        raise ValueError("Please set your actual BRIDGE_API_SECRET from the mobile app.")
    RECORDINGS_DIR.mkdir(parents=True, exist_ok=True)


def generate_hmac_headers(method: str, path: str, sign_body: str = "") -> Dict[str, str]:
    """Generates X-API-KEY, X-TIMESTAMP, and HMAC-SHA256 X-SIGNATURE headers."""
    timestamp = str(int(time.time() * 1000))
    payload = f"{timestamp}:{method.upper()}:{path}:{sign_body}"
    signature = hmac.new(
        API_SECRET.encode("utf-8"),
        payload.encode("utf-8"),
        hashlib.sha256,
    ).hexdigest()

    return {
        "Accept": "application/json",
        "X-API-KEY": API_KEY,
        "X-TIMESTAMP": timestamp,
        "X-SIGNATURE": signature,
    }


def find_bluetooth_loopback_mic():
    """
    Finds the Windows WASAPI loopback device for the Bluetooth Hands-Free speaker
    (captures incoming customer voice). Falls back to default speaker loopback.
    """
    all_loopbacks = sc.all_microphones(include_loopback=True)
    bt_keywords = ("hands-free", "headset", "bluetooth", "hfp", "ag audio")

    for device in all_loopbacks:
        name_lower = device.name.lower()
        if any(keyword in name_lower for keyword in bt_keywords):
            return device

    default_speaker = sc.default_speaker()
    return sc.get_microphone(id=str(default_speaker.id), include_loopback=True)


class DualStreamCallRecorder:
    """
    Captures two audio streams simultaneously during an active call:
      - Left Channel:  Agent Voice (Default Communication Mic / Voicemod / Clownfish)
      - Right Channel: Customer Voice (Bluetooth HFP Speaker Loopback)
    """

    def __init__(self) -> None:
        self._stop_event = threading.Event()
        self._threads: List[threading.Thread] = []
        self._mic_chunks: List[np.ndarray] = []
        self._spk_chunks: List[np.ndarray] = []
        self._lock = threading.Lock()
        self.is_recording = False
        self.current_call: Optional[Dict[str, Any]] = None
        self.started_at: float = 0.0

    def start(self, call_meta: Dict[str, Any]) -> None:
        if self.is_recording:
            return

        self._stop_event.clear()
        self._mic_chunks = []
        self._spk_chunks = []
        self.current_call = call_meta
        self.started_at = time.time()
        self.is_recording = True

        mic_thread = threading.Thread(target=self._capture_agent_mic, daemon=True)
        spk_thread = threading.Thread(target=self._capture_customer_loopback, daemon=True)
        self._threads = [mic_thread, spk_thread]

        mic_thread.start()
        spk_thread.start()
        print(f"[REC START] Call ID: {call_meta.get('commandId')} | Phone: {call_meta.get('phone')}")

    def _capture_agent_mic(self) -> None:
        try:
            agent_mic = sc.default_microphone()
            with agent_mic.recorder(samplerate=SAMPLE_RATE, channels=1, blocksize=BLOCK_SIZE) as rec:
                while not self._stop_event.is_set():
                    if time.time() - self.started_at > MAX_CALL_SECONDS:
                        break
                    data = rec.record(numframes=BLOCK_SIZE)
                    with self._lock:
                        self._mic_chunks.append(data[:, 0].copy())
        except Exception as exc:
            print(f"[WARN] Agent microphone capture interrupted: {exc}")

    def _capture_customer_loopback(self) -> None:
        try:
            bt_loopback = find_bluetooth_loopback_mic()
            with bt_loopback.recorder(samplerate=SAMPLE_RATE, channels=1, blocksize=BLOCK_SIZE) as rec:
                while not self._stop_event.is_set():
                    if time.time() - self.started_at > MAX_CALL_SECONDS:
                        break
                    data = rec.record(numframes=BLOCK_SIZE)
                    with self._lock:
                        self._spk_chunks.append(data[:, 0].copy())
        except Exception as exc:
            print(f"[WARN] Bluetooth loopback capture interrupted: {exc}")

    def stop_and_save(self) -> Optional[Path]:
        if not self.is_recording or not self.current_call:
            return None

        self._stop_event.set()
        for t in self._threads:
            t.join(timeout=2.0)

        self.is_recording = False
        duration_sec = round(time.time() - self.started_at, 2)

        with self._lock:
            mic_audio = np.concatenate(self._mic_chunks) if self._mic_chunks else np.array([], dtype=np.float32)
            spk_audio = np.concatenate(self._spk_chunks) if self._spk_chunks else np.array([], dtype=np.float32)

        max_len = max(len(mic_audio), len(spk_audio))
        if max_len == 0:
            print("[WARN] Empty audio buffer; skipping file save.")
            return None

        if len(mic_audio) < max_len:
            mic_audio = np.pad(mic_audio, (0, max_len - len(mic_audio)), mode="constant")
        if len(spk_audio) < max_len:
            spk_audio = np.pad(spk_audio, (0, max_len - len(spk_audio)), mode="constant")

        stereo_float = np.column_stack((mic_audio, spk_audio))
        stereo_int16 = np.clip(stereo_float * 32767.0, -32768, 32767).astype(np.int16)

        cmd_id = self.current_call.get("commandId", "unknown")
        safe_phone = "".join(c for c in str(self.current_call.get("phone", "call")) if c.isalnum())
        timestamp_str = datetime.now().strftime("%Y%m%d_%H%M%S")
        output_path = RECORDINGS_DIR / f"{timestamp_str}_{safe_phone}_{cmd_id}.wav"

        with wave.open(str(output_path), "wb") as wf:
            wf.setnchannels(2)
            wf.setsampwidth(2)
            wf.setframerate(SAMPLE_RATE)
            wf.writeframes(stereo_int16.tobytes())

        print(f"[REC SAVED] {output_path.name} ({duration_sec}s)")
        return output_path


def fetch_active_call() -> Optional[Dict[str, Any]]:
    path = "/api/bridge/active-call"
    headers = generate_hmac_headers("GET", path, "")
    try:
        resp = requests.get(f"{WEBSITE_URL}{path}", headers=headers, timeout=8)
        if resp.status_code == 200:
            return resp.json().get("activeCall")
        if resp.status_code in (401, 403):
            print("[AUTH ERROR] Website rejected API Key or Secret.")
    except requests.RequestException as exc:
        print(f"[NET WARN] Poll failed: {exc}")
    return None


def upload_recording_with_retry(file_path: Path, call_meta: Dict[str, Any], duration_sec: float) -> bool:
    path = "/api/bridge/recording"
    command_id = str(call_meta.get("commandId", ""))
    phone = str(call_meta.get("phone", ""))
    voice_preset = str(call_meta.get("voicePreset") or "")

    for attempt in range(1, 4):
        try:
            headers = generate_hmac_headers("POST", path, command_id)
            with open(file_path, "rb") as audio_file:
                files = {"audio": (file_path.name, audio_file, "audio/wav")}
                data = {
                    "commandId": command_id,
                    "phone": phone,
                    "voicePreset": voice_preset,
                    "durationSec": str(duration_sec),
                }
                resp = requests.post(
                    f"{WEBSITE_URL}{path}",
                    headers=headers,
                    files=files,
                    data=data,
                    timeout=30,
                )
            if resp.status_code in (200, 201):
                print(f"[UPLOAD OK] Synced {file_path.name} to website.")
                return True
            print(f"[UPLOAD WARN] Attempt {attempt} returned HTTP {resp.status_code}")
        except requests.RequestException as exc:
            print(f"[UPLOAD WARN] Attempt {attempt} network error: {exc}")
        time.sleep(2 * attempt)

    print(f"[UPLOAD FAILED] Kept local backup at {file_path}")
    return False


def run_bridge_recorder_loop() -> None:
    validate_config()
    recorder = DualStreamCallRecorder()
    active_meta: Optional[Dict[str, Any]] = None

    print("==========================================================")
    print(" PC Bluetooth Call Recorder & Website Sync Active")
    print(f" Target Website : {WEBSITE_URL}")
    print(f" Local Backup   : {RECORDINGS_DIR.resolve()}")
    print("==========================================================")

    try:
        while True:
            remote_call = fetch_active_call()

            if remote_call and remote_call.get("status") == "IN_CALL":
                if not recorder.is_recording:
                    active_meta = remote_call
                    recorder.start(remote_call)
            elif recorder.is_recording:
                call_duration = round(time.time() - recorder.started_at, 2)
                saved_file = recorder.stop_and_save()
                if saved_file and active_meta:
                    upload_recording_with_retry(saved_file, active_meta, call_duration)
                active_meta = None

            time.sleep(POLL_INTERVAL_SEC)

    except KeyboardInterrupt:
        print("\n[SHUTDOWN] Stopping recorder cleanly...")
        if recorder.is_recording:
            recorder.stop_and_save()
        sys.exit(0)


if __name__ == "__main__":
    run_bridge_recorder_loop()
