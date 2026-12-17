# The agent

The server owns every AI call; clients never see the provider key.

## Flow

| Input | Endpoint | Applied? |
|---|---|---|
| Typed command | `POST /api/agent/message` | Yes, at once. The answer has a `batch_id`; `POST /api/undo` reverts it. |
| Voice | `POST /api/agent/transcribe` (audio) → transcript shown at once → `POST /api/agent/plan` | No: a confirmation card shows the (editable) transcript and the proposed actions. `POST /api/agent/apply` saves the selected ones and returns a `batch_id` for Undo. Editing the transcript re-plans. |
| Notebook photo | `POST /api/agent/photo` → plan | Same confirmation card. |
| Think with me | `POST /api/agent/message` with `mode: "think"` | Uses the "think" model; changes only when explicitly asked. |

Multi-turn: pass the returned `conversation_id` back, so an answer to a clarifying question continues the same
conversation.

## Tool loop

The model gets the tools (`add_task`, `find_tasks`, `complete_task`, `reschedule_task`, `update_task`,
`delete_task`, `add_followup`, `add_idea`, `add_category`, `weekly_report`). Every tool result is fed back to the
model until it answers in text (at most 8 rounds). If it ends without words, it is asked once more for a short
spoken reply, and failing that a reply is built from the actions. Identical mutating calls within one turn
are applied once.

## Dates

Calendar math is done in code (`server/dabir/dates.py`). The system prompt contains the current local time
(Asia/Tehran by default), a table of the next 14 days (weekday, Gregorian, Jalali) and the next Jalali month
starts. Tools take Gregorian `YYYY-MM-DD` and `HH:MM`, or `in_minutes` for relative times («یه ربع دیگه» = 15).

## Provider and fallback

Any OpenAI-compatible API (`/chat/completions`, `/audio/transcriptions`, `/audio/speech`, `/models`). The main
model gets `ai_fallback_after` seconds (8); on an error or timeout the fallback model is asked once with the full
timeout. Tool calls are only executed from the answer that was actually returned, so an abandoned main-model
answer can never apply anything. A 401/403 (bad key) does not fall back. Every call is logged in `usage_log`
(model, tokens, duration, errors) and the admin panel shows cost when prices are set.

Speech to text sends `language` (the user's language) and the user's vocabulary as `prompt`.

## Evaluation set

`server/dabir/evals/cases.json` (fictional names only) covers self-correction, two commands in one sentence,
delete, reschedule, weekly recurrence, follow-up, idea, vague date, vague task, missing item, relative time,
priority question, drafting a message, speech-recognition errors, "what's left?" and "I did X".

```
AVALAI_API_KEY=... python -m dabir.evals --out report.md
```

Without a key it runs against the mock provider (which only proves the runner works). CI runs it when the
`AVALAI_API_KEY` repository secret exists and writes the table to the job summary.

## Mock provider

`uvicorn --factory dabir.mock_provider:create_app --port 9100` serves an OpenAI-compatible mock for development
and end-to-end tests (scripted answers via `POST /mock/script`, simple Persian/English rules otherwise).
