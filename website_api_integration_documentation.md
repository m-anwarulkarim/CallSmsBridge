# Website Integration & Developer API Documentation (Bridge Protocol v2.4)

এই ডকুমেন্টেশন অনুযায়ী আপনি আপনার মূল ওয়েবসাইটে (`https://yourwebsite.com`) একবার ব্যাকএন্ড API রাউট ও ডাটাবেস টেবিল সেটআপ করে নিলে, আলাদা কোনো ডোমেইন বা রিলে সার্ভার ছাড়াই সরাসরি আপনার **Bridge Server** মোবাইল অ্যাপ এবং **PC Bluetooth Call Recorder**-এর সাথে যুক্ত হয়ে কাজ করবে।

---

## ১. সিস্টেম আর্কিটেকচার ও ডেটা ফ্লো

```text
[Website Admin Panel]
   │  (1) Call / SMS কমান্ড Queue করে (PENDING)
   ▼
[Website Backend & Database] ◄─── (2) HMAC-SHA256 Signed Poll (প্রতি ২.৫ সেকেন্ডে) ─── [Android Bridge App]
   │                                                                                         │
   │  (4) Call Recording (.wav) আপলোড ও স্ট্যাটাস আপডেট                                     │ (3) SIM দিয়ে Call / SMS
   ▼                                                                                         ▼
[PC Bluetooth Call Recorder] ◄─── (Bluetooth HFP Audio Stream) ─────────────────────── [Phone SIM Card]
```

---

## ২. নিরাপত্তার নিয়ম (HMAC-SHA256 Authentication)

মোবাইল অ্যাপ এবং পিসি রেকর্ডার থেকে ওয়েবসাইটে আসা প্রতিটি রিকোয়েস্টের হেডারে নিচের ৩টি তথ্য পাঠানো হয়:

| Header Name | বিবরণ | উদাহরণ |
| :--- | :--- | :--- |
| **`X-API-KEY`** | মোবাইল অ্যাপে জেনারেট হওয়া পাবলিক কী | `brg_live_9f8a7b6c5d4e3f2a1b0c` |
| **`X-TIMESTAMP`** | রিকোয়েস্ট পাঠানোর Unix Epoch Milliseconds | `1795971200000` |
| **`X-SIGNATURE`** | `API_SECRET` দিয়ে তৈরি Hex `HMAC-SHA256` সিগনেচার | `a3f19c8e...` |

### সিগনেচার তৈরির ফরম্যাট:
```text
{X-TIMESTAMP}:{HTTP_METHOD}:{REQUEST_PATH_WITH_QUERY}:{SIGN_BODY}
```

* **`GET /api/bridge/poll` এর জন্য:**
  `1795971200000:GET:/api/bridge/poll:` *(বডি খালি থাকবে)*
* **`POST /api/bridge/connect` ও `POST /api/bridge/status` এর জন্য:**
  `1795971200000:POST:/api/bridge/status:{"commandId":"cmd_101",...}` *(সম্পূর্ণ Raw JSON বডি)*
* **`POST /api/bridge/recording` (Multipart Upload) এর জন্য:**
  `1795971200000:POST:/api/bridge/recording:cmd_101` *(বডি হিসেবে শুধু `commandId` স্ট্রিং)*

---

## ৩. ডাটাবেস স্কিমা (Database Schema)

আপনার ওয়েবসাইটের ডাটাবেসে (MySQL / PostgreSQL / Prisma / MongoDB) নিচের ৩টি টেবিল বা কালেকশন রাখুন:

### ক. `bridge_settings` (অ্যাডমিন প্যানেল থেকে সেভ করা Key ও Secret)
```sql
CREATE TABLE bridge_settings (
  id INT PRIMARY KEY DEFAULT 1,
  site_name VARCHAR(100) NOT NULL DEFAULT 'Main Website',
  api_key VARCHAR(128) NOT NULL,
  api_secret VARCHAR(256) NOT NULL,
  updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
);
```

### খ. `bridge_commands` (কল ও এসএমএস কমান্ড কিউ এবং লাইভ স্ট্যাটাস)
```sql
CREATE TABLE bridge_commands (
  id VARCHAR(64) PRIMARY KEY,
  type ENUM('CALL', 'SMS') NOT NULL,
  phone VARCHAR(30) NOT NULL,
  message TEXT NULL,
  sim_slot TINYINT NOT NULL DEFAULT 0,
  voice_preset VARCHAR(64) NULL,
  status ENUM('PENDING', 'DISPATCHED', 'DIALING', 'RINGING', 'IN_CALL', 'ENDED', 'QUEUED', 'SENT', 'DELIVERED', 'FAILED') NOT NULL DEFAULT 'PENDING',
  audio_route VARCHAR(100) NULL,
  recording_url VARCHAR(512) NULL,
  duration_sec DECIMAL(8,2) NULL,
  error_message TEXT NULL,
  created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
);
```

---

## ৪. ওয়েবসাইটে তৈরি করার ৫টি API Endpoint

### Endpoint 1: `POST /api/bridge/connect` (হ্যান্ডশেক ও ভেরিফিকেশন)
মোবাইল অ্যাপে **Test Ping** বা প্রথমবার কানেক্ট করলে এই রাউটে হিট হয়।

* **Response (`200 OK`):**
```json
{
  "success": true,
  "siteName": "Main Store",
  "message": "Bridge verified and connected"
}
```

---

### Endpoint 2: `GET /api/bridge/poll` (পেন্ডিং কল ও এসএমএস কমান্ড সংগ্রহ)
মোবাইল অ্যাপ প্রতি ২.৫ সেকেন্ড পরপর এই রাউটে হিট করে `PENDING` থাকা কমান্ডগুলো নিয়ে যায়।

* **গুরুত্বপূর্ণ নিয়ম:** যে কমান্ডগুলো রেসপন্সে রিটার্ন করবেন, সাথে সাথে সেগুলোর স্ট্যাটাস ডাটাবেসে `PENDING` থেকে **`DISPATCHED`** করে দেবেন, যাতে পরের পোলে একই কমান্ড দ্বিতীয়বার না যায়।
* **Response (`200 OK`):**
```json
{
  "success": true,
  "commands": [
    {
      "id": "cmd_1795971201",
      "type": "CALL",
      "phone": "01712345678",
      "simSlot": 0,
      "voicePreset": "Deep Male"
    },
    {
      "id": "cmd_1795971202",
      "type": "SMS",
      "phone": "01819876543",
      "message": "আপনার অর্ডারটি কনফার্ম করা হয়েছে।",
      "simSlot": 0
    }
  ]
}
```

---

### Endpoint 3: `POST /api/bridge/status` (লাইভ কল ও এসএমএস ডেলিভারি রিপোর্ট)
ফোন থেকে কল ডায়াল, রিসিভ, শেষ বা এসএমএস ডেলিভারি হলে অ্যাপ এই রাউটে আপডেট পাঠায়।

* **Request Body (Call Update):**
```json
{
  "commandId": "cmd_1795971201",
  "type": "CALL",
  "phone": "01712345678",
  "status": "IN_CALL",
  "audioRoute": "Bluetooth HFP (DESKTOP-PC)",
  "voicePreset": "Deep Male",
  "error": null
}
```
* **Request Body (SMS Update):**
```json
{
  "commandId": "cmd_1795971202",
  "type": "SMS",
  "phone": "01819876543",
  "status": "DELIVERED",
  "error": null
}
```
* **Response (`200 OK`):**
```json
{ "success": true }
```

---

### Endpoint 4: `GET /api/bridge/active-call` (পিসি ব্লুটুথ রেকর্ডারের জন্য)
পিসিতে চলমান `pc_bluetooth_call_recorder.py` স্ক্রিপ্টটি এই রাউটে চেক করে বর্তমানে কোনো কল `IN_CALL` অবস্থায় আছে কি না।

* **Response (`200 OK` — যখন কল চালু থাকে):**
```json
{
  "success": true,
  "activeCall": {
    "commandId": "cmd_1795971201",
    "phone": "01712345678",
    "status": "IN_CALL",
    "voicePreset": "Deep Male"
  }
}
```
* **Response (`200 OK` — যখন কোনো কল চালু নেই):**
```json
{
  "success": true,
  "activeCall": null
}
```

---

### Endpoint 5: `POST /api/bridge/recording` (কল রেকর্ডিং ফাইল আপলোড)
কল শেষ হওয়ামাত্রই পিসি রেকর্ডার `multipart/form-data` ফরম্যাটে স্টেরিও `.wav` ফাইলটি এখানে পাঠায়।

* **Form Fields:**
  * `audio`: Binary `.wav` file (`audio/wav`)
  * `commandId`: কলের ইউনিক আইডি (যেমন: `cmd_1795971201`)
  * `phone`: কাস্টমারের নাম্বার
  * `voicePreset`: ব্যবহৃত ভয়েস প্রিসেটের নাম
  * `durationSec`: কল রেকর্ডের মোট সেকেন্ড
* **Response (`201 Created`):**
```json
{
  "success": true,
  "recordingUrl": "/uploads/recordings/20261128_01712345678_cmd_1795971201.wav"
}
```

---

## ৫. রেডিমেড ব্যাকএন্ড কোড (Next.js App Router / Node.js)

### ১. সিগনেচার ভেরিফিকেশন হেল্পার (`lib/bridgeAuth.ts`)
```typescript
import crypto from 'crypto';

export async function verifyBridgeAuth(
  req: Request,
  signBody: string,
  storedApiKey: string,
  storedApiSecret: string
): Promise<boolean> {
  const apiKey = req.headers.get('x-api-key') || '';
  const timestamp = req.headers.get('x-timestamp') || '';
  const signature = req.headers.get('x-signature') || '';

  if (!storedApiKey || !storedApiSecret || apiKey !== storedApiKey) {
    return false;
  }

  // Prevent replay attacks older than 5 minutes
  const ageMs = Math.abs(Date.now() - Number(timestamp));
  if (!Number.isFinite(ageMs) || ageMs > 5 * 60 * 1000) {
    return false;
  }

  const url = new URL(req.url);
  const pathWithQuery = url.pathname + url.search;
  const payload = `${timestamp}:${req.method.toUpperCase()}:${pathWithQuery}:${signBody}`;

  const expected = crypto
    .createHmac('sha256', storedApiSecret)
    .update(payload)
    .digest('hex');

  const sigBuf = Buffer.from(signature, 'utf8');
  const expBuf = Buffer.from(expected, 'utf8');
  if (sigBuf.length !== expBuf.length) return false;

  return crypto.timingSafeEqual(sigBuf, expBuf);
}
```

### ২. রেকর্ডিং আপলোড হ্যান্ডলার (`app/api/bridge/recording/route.ts`)
```typescript
import { NextResponse } from 'next/server';
import { writeFile, mkdir } from 'fs/promises';
import path from 'path';
import { verifyBridgeAuth } from '@/lib/bridgeAuth';

export async function POST(req: Request) {
  try {
    const formData = await req.formData();
    const audioFile = formData.get('audio') as File | null;
    const commandId = String(formData.get('commandId') || '');
    const phone = String(formData.get('phone') || '');
    const durationSec = Number(formData.get('durationSec') || 0);

    // Fetch API Key & Secret from your DB or .env
    const apiKey = process.env.BRIDGE_API_KEY || '';
    const apiSecret = process.env.BRIDGE_API_SECRET || '';

    const isValid = await verifyBridgeAuth(req, commandId, apiKey, apiSecret);
    if (!isValid) {
      return NextResponse.json({ success: false, message: 'Unauthorized' }, { status: 401 });
    }

    if (!audioFile || !commandId) {
      return NextResponse.json({ success: false, message: 'Missing audio or commandId' }, { status: 400 });
    }

    const uploadDir = path.join(process.cwd(), 'public', 'uploads', 'recordings');
    await mkdir(uploadDir, { recursive: true });

    const safeName = `${Date.now()}_${phone.replace(/\D/g, '')}_${commandId.replace(/[^a-zA-Z0-9_-]/g, '')}.wav`;
    const filePath = path.join(uploadDir, safeName);

    const bytes = await audioFile.arrayBuffer();
    await writeFile(filePath, Buffer.from(bytes));

    const recordingUrl = `/uploads/recordings/${safeName}`;

    // TODO: Update your database `bridge_commands` table:
    // UPDATE bridge_commands SET recording_url = recordingUrl, duration_sec = durationSec WHERE id = commandId

    return NextResponse.json({ success: true, recordingUrl }, { status: 201 });
  } catch (error) {
    return NextResponse.json({ success: false, message: 'Upload failed' }, { status: 500 });
  }
}
```

---

## ৬. ওয়েবসাইট অ্যাডমিন প্যানেল UI চেকলিস্ট

আপনার ওয়েবসাইটের ড্যাশবোর্ডে নিচের ৪টি অংশ রাখলে সিস্টেমটি শতভাগ পূর্ণাঙ্গ হবে:
1. **Bridge Credentials সেটিংস কার্ড:** যেখানে মোবাইল অ্যাপ থেকে কপি করা `API Key` ও `API Secret` পেস্ট করে সেভ করা যাবে।
2. **Click-to-Call বাটন ও মডাল:** প্রতিটি কাস্টমার বা অর্ডারের পাশে **Call** বাটন, যেখান থেকে `SIM 1 / SIM 2` এবং `Voice Preset` (যেমন: `Normal`, `Deep Male`) সিলেক্ট করে `bridge_commands` টেবিলে `PENDING` কমান্ড তৈরি হবে।
3. **SMS ডিসপ্যাচার:** কাস্টমারের নাম্বারে বাংলা বা ইংরেজি কনফার্মেশন মেসেজ পাঠানোর ফর্ম।
4. **Live Call Logs ও Audio Player:** টেবিলের প্রতিটি কলের পাশে লাইভ ব্যাজ (`DIALING`, `IN_CALL`, `ENDED`) এবং কল শেষ হলেই স্বয়ংক্রিয়ভাবে যুক্ত হওয়া `<audio controls src={recording_url} />` প্লেয়ার।