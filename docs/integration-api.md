# QPaperQC Integration API — receiving a manuscript

Lets another system send a manuscript into QPaperQC (step 1, Receiving Manuscript). Priority and
Digital Typing then continue in QPaperQC as usual.

## Request

`POST /api/v1/integration/manuscripts` — `multipart/form-data`

Header: `X-API-Key: <your tenant's API key>` (Settings → Integration API Keys)

| Field | Required | Notes |
|---|---|---|
| `programCode` | yes | Program code as in Masters → Program |
| `subject` | yes | Subject name, exactly as in Masters → Subject (case ignored) |
| `code` | yes | The manuscript's code |
| `processingDate` | yes | `YYYY-MM-DD` |
| `language` | no | e.g. `ENGLISH`, `HINDI`, `MARATHI`, `GUJARATI`, `BILINGUAL`; default `ENGLISH` |
| `field1` … `field5` | no | Free text |
| `paperLayout` | no | **New.** `NORMAL` or `SECTIONED`. Leave it out for `NORMAL`. |
| `file` | yes | The manuscript (PDF or image), up to 40 MB |

### `paperLayout`

- `NORMAL` — questions numbered through the paper (most papers). This is what you get when the field
  is not sent, so existing integrations keep working unchanged.
- `SECTIONED` — school-style papers split into sections (प्र.१ अ) / ब) …), where each section has its
  own instruction and numbers its questions from 1 again. QPaperQC then captures each section and its
  instruction, and numbers questions with their section (e.g. `प्र.१ अ) 1`).
- Any other value is rejected with HTTP 400 and a message, so a typo can't silently change how a paper
  is read.

## Response

`201 Created`

```json
{ "transactionId": "PM-20261021-AB12CD", "status": "PENDING_PROCESSING", "createdAt": "2026-10-21T08:15:00Z" }
```

Errors: `400` with `{"error": "…"}` for a missing/invalid field or unknown program/subject; `401/403` for
a missing or invalid API key; `400` "File is too large" above 40 MB.
