# Website Integration API Documentation (Bridge Protocol v2.4)

Complete developer specification for integrating your main website (`https://yourwebsite.com`) with the **Bridge Server v2.4** Android app and **PC Bluetooth Call Recorder**.

---

## 1. Environment Variables
Generate your credentials inside the **Bridge Server** Android app (`API Credentials` -> `Copy .env`) and add them to your website's `.env` file:

```env
BRIDGE_API_KEY="brg_live_xxxxxxxxxxxxxxxxxxxx"
BRIDGE_API_SECRET="sec_xxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxx"
```

---

## 2. Security & HMAC-SHA256 Authentication

Every request from the Android app and PC recorder includes three headers:
- `X-API-KEY`: Your public key (`BRIDGE_API_KEY`)
- `X-TIMESTAMP`: Unix epoch milliseconds
- `X-SIGNATURE`: Hex-encoded `HMAC-SHA256` signature generated with `BRIDGE_API_SECRET` over:
  ```text
  {timestamp}:{HTTP_METHOD}:{PATH_WITH_QUERY}:{SIGN_BODY}
  ```
  - For `GET` requests (`/api/bridge/poll`, `/api/bridge/active-call`): `SIGN_BODY` is empty `""`.
  - For JSON `POST` requests (`/api/bridge/connect`, `/api/bridge/status`): `SIGN_BODY` is the raw JSON string.
  - For Multipart file upload (`POST /api/bridge/recording`): `SIGN_BODY` is the `commandId` form field string.

### TypeScript / Node.js Verification Helper (`lib/bridge-auth.ts`)
```typescript
import crypto from 'crypto';

export function verifyBridgeSignature(
  req: Request,
  signBody: string = ''
): boolean {
  const apiKey = req.headers.get('x-api-key') || '';
  const timestamp = req.headers.get('x-timestamp') || '';
  const signature = req.headers.get('x-signature') || '';

  if (!process.env.BRIDGE_API_KEY || apiKey !== process.env.BRIDGE_API_KEY) {
    return false;
  }

  // Reject replay attacks older than 5 minutes
  const ageMs = Math.abs(Date.now() - Number(timestamp));
  if (!Number.isFinite(ageMs) || ageMs > 5 * 60 * 1000) {
    return false;
  }

  const url = new URL(req.url);
  const pathWithQuery = url.pathname + url.search;
  const payload = `${timestamp}:${req.method.toUpperCase()}:${pathWithQuery}:${signBody}`;

  const expected = crypto
    .createHmac('sha256', process.env.BRIDGE_API_SECRET || '')
    .update(payload)
    .digest('hex');

  const sigBuf = Buffer.from(signature, 'utf8');
  const expBuf = Buffer.from(expected, 'utf8');
  if (sigBuf.length !== expBuf.length) return false;

  return crypto.timingSafeEqual(sigBuf, expBuf);
}
```

---

## 3. Database Schema (Prisma ORM Example)

```prisma
model BridgeCommand {
  id           String   @id @default(cuid())
  type         String   // "CALL" | "SMS"
  phone        String
  message      String?  // Required for SMS
  simSlot      Int      @default(0) // 0 = SIM 1, 1 = SIM 2
  voicePreset  String?  // Optional e.g. "Deep Male"
  status       String   @default("PENDING") // PENDING, DISPATCHED, DIALING, RINGING, IN_CALL, ENDED, QUEUED, SENT, DELIVERED, FAILED
  audioRoute   String?  // e.g. "Bluetooth HFP (DESKTOP-PC)"
  recordingUrl String?  // Uploaded WAV/MP3 URL
  durationSec  Float?
  error        String?
  createdAt    DateTime @default(now())
  updatedAt    DateTime @updatedAt
}
```

---

## 4. Required 5 API Endpoints on Your Website

### Endpoint 1: `POST /api/bridge/connect` (Handshake & Ping Check)
Verifies credentials when you tap **Test Ping** or **Save & Connect Website** in the app.
- **Response (`200 OK`):**
  ```json
  {
    "success": true,
    "siteName": "Main Store",
    "message": "Bridge verified and connected"
  }
  ```

### Endpoint 2: `GET /api/bridge/poll` (Fetch Pending Call & SMS Commands)
Polled every 2.5 seconds by the Android app. Fetch `PENDING` commands, atomically mark them `DISPATCHED`, and return them.
- **Response (`200 OK`):**
  ```json
  {
    "success": true,
    "commands": [
      {
        "id": "clx901call",
        "type": "CALL",
        "phone": "01712345678",
        "simSlot": 0,
        "voicePreset": "Deep Male"
      },
      {
        "id": "clx902sms",
        "type": "SMS",
        "phone": "01819876543",
        "message": "আপনার অর্ডারটি কনফার্ম করা হয়েছে।",
        "simSlot": 0
      }
    ]
  }
  ```

### Endpoint 3: `POST /api/bridge/status` (Live Execution & Delivery Status)
Receives real-time call states (`DIALING`, `RINGING`, `IN_CALL`, `ENDED`, `FAILED`) and SMS states (`QUEUED`, `SENT`, `DELIVERED`, `FAILED`) from the phone.
- **Request Body:**
  ```json
  {
    "commandId": "clx901call",
    "type": "CALL",
    "phone": "01712345678",
    "status": "IN_CALL",
    "simSlot": 0,
    "audioRoute": "Bluetooth HFP (DESKTOP-PC)",
    "voicePreset": "Deep Male",
    "error": null
  }
  ```
- **Response (`200 OK`):** `{ "success": true }`

### Endpoint 4: `GET /api/bridge/active-call` (PC Recorder Trigger)
Polled every 1.5 seconds by `pc_bluetooth_call_recorder.py`. Returns the most recent `CALL` command currently in `IN_CALL` status so the PC automatically records both audio channels.
- **Response (`200 OK` when call is active):**
  ```json
  {
    "activeCall": {
      "commandId": "clx901call",
      "phone": "01712345678",
      "status": "IN_CALL",
      "voicePreset": "Deep Male"
    }
  }
  ```
- **Response (`200 OK` when idle):**
  ```json
  {
    "activeCall": null
  }
  ```

### Endpoint 5: `POST /api/bridge/recording` (Auto-Upload Call Recording)
Receives `multipart/form-data` from the PC Bluetooth recorder immediately after a call ends:
- `audio`: Stereo `.wav` file (`Left = Agent Voice`, `Right = Customer Voice`)
- `commandId`: Command ID string (also used as `signBody` for `X-SIGNATURE`)
- `phone`: Customer phone number
- `voicePreset`: Active voice preset label
- `durationSec`: Call duration in seconds
- **Response (`200 OK`):**
  ```json
  {
    "success": true,
    "recordingUrl": "/uploads/recordings/20261128_01712345678_clx901call.wav"
  }
  ```
