# AI Inbox Sync

A self-hosted implementation of `hub-sync-contract-v1` for Android and the PC widget. It uses Node.js built-ins and a single SQLite database. Run one server process per database.

## Start

Use Node.js 24 (minimum 22.13.0). From the repository root, run

```sh
cd sync-server
npm start
```

You can also use `node src/server.mjs` in this directory. No install step is required. Run `npm test` here or `node --test sync-server/test/sync.test.mjs` from the repository root. Tests use temporary databases on loopback.

1. Open [the local health check](http://127.0.0.1:8787/api/v1/health) on the host and look for `"ok":true`.
2. Connect both devices to the same trusted Wi-Fi network. On the phone, try the printed LAN URL with `/api/v1/health` appended. Choose the address of the Wi-Fi adapter if virtual adapters are listed. Allow inbound TCP 8787 on the private network only. Guest Wi-Fi may block device-to-device connections.
3. Enter the **server URL** such as `http://192.168.1.20:8787` on Android and the PC. A PC running the server can use `http://127.0.0.1:8787`. Register once and sign in to the same account on the other device. Each login creates a device ID.
4. Stop with Ctrl+C. SIGINT and SIGTERM close HTTP and SQLite. Keep the data directory between runs.

Plain HTTP exposes credentials and messages to anyone who can read the traffic. Use HTTPS for sensitive data, untrusted networks and clients that block cleartext HTTP.

## Environment

Paths are relative to the working directory. Set variables in the process environment before startup.

| Name | Default | Meaning |
| --- | --- | --- |
| `HOST` | `0.0.0.0` | Listens on all IPv4 interfaces. Set `127.0.0.1` for local use or a same-host proxy. |
| `PORT` | `8787` | HTTP port |
| `DATA_DIR` | `./data` | Persistent directory |
| `DB_PATH` | `<DATA_DIR>/sync.sqlite` | SQLite file with WAL and foreign keys |
| `JWT_SECRET` | Generated on first run | A 32-byte random key encoded as hex in `<DATA_DIR>/.jwt-secret`. An environment override should be equally unpredictable and stable. |

The database contains message text, todos, briefings and settings in plaintext. Restrict file access to the service account. Stop the server before copying the database and secret for backup. Preserve any SQLite sidecar files. Changing the signing key invalidates existing sessions. Passwords use salted scrypt hashes. Only a SHA-256 hash and masked preview of each webhook token are stored.

## HTTPS deployment

Bind the server to loopback behind a TLS reverse proxy. Configure a trusted hostname, forward the original host and set `X-Forwarded-Proto` to `https` so generated ingest URLs use the public origin. For example, inside an existing nginx HTTPS server block use

```nginx
location /api/v1/ {
    client_max_body_size 2m;
    proxy_set_header Host $http_host;
    proxy_set_header X-Forwarded-Proto $scheme;
    proxy_pass http://127.0.0.1:8787;
}
```

Registration is open to anyone who can reach the service. Restrict access at the proxy or use a private network. Consider blocking `/api/v1/auth/register` at the proxy after setup. Avoid logging authorization headers, webhook tokens or request bodies. The built-in limit counts 20 registration/login attempts per socket IP in a sliding minute. Clients behind one proxy share that allowance. Apply per-client limits at the proxy too.

## API

Prefix all routes with `/api/v1`. Send UTF-8 JSON bodies up to 2 MiB. Apart from health, registration, login and webhook ingest, every endpoint requires `Authorization: Bearer <JWT>`. Browser tools can use CORS with explicit headers. The service does not use cookies.

| Method and path | Request and response |
| --- | --- |
| `GET /health` | Returns `ok`, `service`, `protocolVersion` and `serverTimeMillis`. |
| `POST /auth/register`, `POST /auth/login` | Send `username`, `password`, `deviceName` and `platform` (`android`, `windows` or `web`). Receive `token`, `user`, `device` and `serverTimeMillis`. |
| `GET /auth/me` | Returns `user` and `devices`. |
| `POST /auth/logout` | Revokes the current JWT and returns `{"ok":true}`. HS256 sessions expire after 30 days. |
| `POST /sync/push` | Send the session's `deviceId` and any of `messages`, `todos`, `briefings`, `rulesBundle`. Returns `ok`, numeric `accepted` counts (`messages`, `todos`, `briefings`, `rules`), `serverSeq` and `serverTimeMillis`. |
| `GET /sync/pull?sinceSeq=0&limit=200` | Returns those three arrays, optional changed `rulesBundle`, `serverSeq`, `hasMore` and `serverTimeMillis`. Page size is 1–1000. |
| `GET /dashboard` | Returns `urgentCount` (P0), `importantCount` (P1), `openTodoCount` (OPEN and SNOOZED), `latestBriefing` or null, up to 20 `recentImportantMessages` newest first, `activeTodos`, `serverSeq` and `serverTimeMillis`. Deleted rows are excluded. |
| `POST /webhooks/token` | Creates or rotates a token and returns `webhookToken`, `maskedPreview` and `ingestUrl`. Rotation immediately invalidates the previous token. |
| `GET /webhooks/token` | Returns `configured` and `maskedPreview` or null. |
| `POST /ingest/webhook` | Requires the webhook token. Returns `ok`, `message`, `todo` or null, `serverSeq` and `serverTimeMillis`. |

Registration returns 201 and other successful API calls return 200. Usernames are case-sensitive (1–64 characters), device names are 1–128 characters and new passwords are 8–256 characters. Errors have the shape `{"error":"..."}`. Expect 400 for invalid input, 401 for invalid credentials, 403 for a device mismatch, 409 for duplicate registration, 413 for oversized bodies and 429 for the authentication limit.

### Sync example

Replace `deviceId` with the ID from the current session. Use stable item IDs and integer Unix milliseconds. Both `settingsJson` and briefing `contentJson` contain JSON objects or arrays serialized as strings. Exclude credentials before sending settings. Credential markers cause the entire push to fail.

```json
{
  "deviceId": "replace-with-device-id",
  "messages": [{
    "syncId": "msg-1", "sourceType": "WECHAT", "chatType": "DIRECT",
    "body": "Submit assignment", "priority": "P1", "originPlatform": "android",
    "receivedAtMillis": 1797552000000, "updatedAtMillis": 1797552000000
  }],
  "rulesBundle": {
    "updatedAtMillis": 1797552000000,
    "settingsJson": "{\"keywords\":[\"assignment\"]}"
  }
}
```

Each user has one counter across all devices and webhooks. A write replaces the current row when its `updatedAtMillis` is equal to or newer than the stored time. Older writes succeed with zero accepted changes for those items. Messages and todos use `syncId`, briefings use `briefingDate` (`YYYY-MM-DD`), and settings have one row per user. Send a full message or todo with `deleted: true` to sync a deletion.

Start pulling at zero. Apply all changes in each page, then save its `serverSeq` as the next `sinceSeq`. Repeat while `hasMore` is true. **Only advance the pull cursor from a completed pull page.** A push or dashboard may report changes the device has yet to download. Replaced versions can leave gaps. Empty pages report the current account sequence.

### Webhook relays

Save the full token when issued. Send it in `X-Webhook-Token` or `Authorization: Bearer <webhookToken>` to the ingest URL. Keep tokens out of URLs. For providers unable to set these headers, use a trusted relay that verifies the provider's signature before adding the token. In particular, the server accepts GitHub event JSON with `X-GitHub-Event` and authenticates the relay token. It does not verify GitHub delivery signatures itself.

Supported GitHub events are `issues`, `pull_request`, `pull_request_review`, `issue_comment`, `check_run`, `workflow_run`, `release` and `ping`. Reviews, review requests, assignments, opened or reopened items and failed checks or workflows default to P1. Other supported inputs include DingTalk robot and work messages, Discord content and embeds, Feishu text messages and Slack events. Set `sourceType` explicitly for ambiguous relays. Generic JSON defaults to CUSTOM and P2.

```json
{
  "sourceType": "CUSTOM",
  "title": "Assignment due",
  "body": "Upload the PDF",
  "priority": "P1",
  "externalUrl": "https://example.org/assignment"
}
```

Each delivery creates a new message. P0, P1 or `actionRequired: true` also creates a linked OPEN todo in the same transaction. Deduplicate retries in the relay if needed.
