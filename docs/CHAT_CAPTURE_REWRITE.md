# Chat capture rewrite — first implementation slice

## Why this change exists

Version 0.9.14 used a broad accessibility-node text harvest. Any non-editable text node in a large vertical band could become a chat line, with sender attribution applied afterward. This made button descriptions and composer chrome eligible for ingestion. OCR likewise classified whole-screen text lines by horizontal position.

## Implemented in this slice

- Added `ChatBubbleClassifier` as a conservative structural gate before accessibility text enters the transcript.
- Rejects editable inputs, common composer/tool labels, timestamps, tiny control-sized bounds, and untrusted content-description-only nodes without message ancestry.
- Restricts both accessibility and OCR candidates to the central conversation band, excluding the header and bottom composer/tool area.
- OCR now uses the same geometric chat-band rule before sender attribution.
- Exposes accepted accessibility/OCR candidate counts in the overlay for first-line diagnostics.
- Adds regression tests for plus controls, input drafts, bottom toolbar text, message text, content-description ancestry, and OCR band filtering.

## Important limitations (not yet solved)

- The WeChat UI's exact node IDs and hierarchy have not been verified against a live OPPO Find X7 / current WeChat build. This slice deliberately does not invent resource IDs.
- The classifier is a conservative generic gate, not yet a full WeChat-specific bubble adapter. A real device accessibility-tree dump is required to build and validate selectors for the user's exact WeChat version.
- OCR still uses ML Kit full-frame recognition before filtering candidate lines; true per-bubble crop OCR and bubble segmentation are the next step.
- Sender attribution still uses semantic hints plus conservative geometry; it must be validated against left/right bubble samples from the target device.
- No real-device acceptance is claimed by CI.

## Next implementation steps

1. Add a WeChat adapter with explicit chat-window detection and message-row/container extraction.
2. Add bubble geometry grouping so child text nodes are grouped into one message bubble.
3. Add per-bubble OCR crops from MediaProjection frames and coordinate mapping to the accessibility tree.
4. Fuse channels by normalized text + spatial overlap + chronology; allow OCR-only messages when no accessibility anchor exists, while marking source/confidence.
5. Add a diagnostic export of sanitized node metadata (class, resource ID, bounds, click/edit flags; no message contents unless user explicitly enables it).
6. Validate on OPPO Find X7 / ColorOS 16 / actual WeChat version before declaring the issue fixed.

## Acceptance boundary

Passing unit tests and GitHub Actions proves compilation and deterministic classifier behavior only. It does not prove WeChat can be read on a real phone. The release must be tested against the actual WeChat screen before claiming the plus button and message extraction issues are resolved.

## 0.9.17 — OPPO field-feedback follow-up

The OPPO Find X7 user reported that a confirmed WeChat conversation with the keyboard visible still showed `no-bottom-composer` and zero accessibility/OCR candidates. The previous gate used fixed full-screen-height fractions and required an editable accessibility node, so a missing or IME-resized composer could prevent either capture path. This patch uses the real app/keyboard viewport, recognises explicit chat toolbar evidence or keyboard plus semantic message evidence, rejects search pages, and exposes node/control/title/keyboard counts without message text. The same confirmed composer boundary scopes OCR. It also avoids recycling an OCR bitmap when the cropped bitmap is identical to its source.

Android's MediaProjection consent ends on lock or system revocation (Android 15 QPR1+); each new capture session requires user approval. On stop, the overlay now states that screenshot authorization ended and offers reauthorization, while accessibility reading remains independent. Locked windows are excluded and stale OCR text is invalidated. Explicit manual stop remains distinct from system termination.

**Verification:** run the regression tests, build the APK, then verify on the user's phone with an actual WeChat chat (keyboard open/closed), a search page, and lock/unlock. CI does not establish device acceptance. If the gate still fails, record only the diagnostic counts, not private chat content.
