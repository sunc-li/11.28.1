# Grok Social Product Baseline

This document is the acceptance baseline for future releases. A bug fix must not silently remove an existing requirement.

## Product principles
- Android-native floating social conversation coach.
- Simplified Chinese UI.
- Offline-first: local capture, parsing, contact isolation, analysis fallback, and user-owned memory remain available without a cloud key.
- DeepSeek is opt-in, disabled by default, with clear disclosure of what leaves the device and possible cost.
- Never send a message automatically.
- Model weights are user-imported; never silently download or bundle multi-GB weights in the APK.
- Distinguish observed facts, inferred possibilities, and unknowns.

## Capture and attribution
- Initial supported app package families: WeChat, QQ/TIM, Douyin.
- Poll active supported chat window every 2 seconds; accessibility events may trigger an additional capture.
- Merge duplicate accessibility nodes representing the same visible bubble; preserve repeated identical text at different vertical positions.
- Exclude UI chrome, timestamps, input controls, and non-message labels from message counts.
- The floating coach window must be secure/excluded from MediaProjection frames; OCR must never treat coach title, buttons, or suggestions as chat or contact names.
- OCR is an input supplement only. A single analysis owner must publish suggestions; OCR must not run a competing cloud inference that overwrites the current result.
- Attribute sender using bubble/container evidence where available; preserve UNKNOWN when evidence is insufficient.
- Gate accessibility and OCR candidates through structural chat-region rules; editable composer nodes, tool buttons, timestamps, and bottom toolbar controls must never become messages.
- Keep capture diagnostics for accepted accessibility/OCR candidate counts and provenance; do not claim WeChat support is verified until tested against the actual target device and app version.
- Counts must reflect unique visible messages, not raw accessibility nodes.
- Latest chronological message controls analysis. Never silently substitute an older incoming message when the latest message is UNKNOWN.
- Keep each contact and source app conversation isolated.

## Analysis lifecycle
- Debounce bursts of accessibility events before model inference.
- A result must be associated with the exact snapshot/generation that produced it.
- Stale generations must never overwrite newer results.
- Do not rerun generation for duplicate snapshots.
- Preserve the last valid answer while a new analysis is queued.
- Local analysis must continue when the keyboard closes; cloud analysis obeys the explicit user setting and current privacy gate.
- 10-second idle follow-up rule remains: only after a confirmed incoming message, and only while the compose box and keyboard are active.

## Coach capabilities
- Understand the latest message in full conversational context.
- Directly answer concrete questions before suggesting a follow-up.
- Support persona presentation, natural flirting, humor, conversational tension, measured push-pull, empathy, emotional validation, topic transitions, copywriting, and relationship-stage reasoning.
- Do not fabricate the user's personal facts, plans, credentials, experiences, or promises.
- Avoid repetitive canned responses; cite the concrete phrase or detail being answered.
- Respect explicit boundaries and consent.

## Memory and learning
- Maintain the user's persona and separate per-contact profiles.
- Store user feedback and strategy notes locally.
- Imported learning material is reference material, never a replacement for current conversation facts.
- Every imported source should retain its source URL/title where available.
- User controls deletion of the local knowledge library.

## Multimodal roadmap
- Images: OCR plus semantic image understanding, including stickers/memes.
- Video: transcript/audio extraction and representative key-frame understanding.
- Web learning: extract accessible article/video transcripts, summarize strategies, retain provenance, and let the user approve material before adding it to the knowledge library.
- A URL-only reference is not considered learned content.

## Release acceptance
- CI build must succeed and APK archive integrity must pass.
- Report the exact build type and SHA-256.
- Never claim real-device, WeChat, QQ, or Douyin acceptance without device testing.
- Every release report must separate implemented, CI-verified, and real-device-unverified items.
