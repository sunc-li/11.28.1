# Social Coaching Upgrade

## Product goal
Turn the assistant from a small fixed-reply classifier into a context-aware social communication coach. It should help the user communicate authentically, not manipulate another person.

## Coaching dimensions
- Authentic persona: consistent voice, real strengths, interests, values, communication preferences, and boundaries. Never fabricate identity, status, experience, or commitments.
- Copywriting: concise, natural, platform-appropriate wording; offer tone variants only when useful.
- Emotional value and empathy: respond to the other person's actual words and feelings, not generic comfort templates.
- Conversation skills: answer direct questions first, pick up concrete details, ask one open question at a time, balance sharing and curiosity.
- Guidance: identify a useful next step and explain why it fits the current relationship stage.
- Push-pull: use only healthy conversational contrast, playful banter, pacing, and natural space. Never recommend deliberate silent treatment, jealousy induction, anxiety, coercion, deception, PUA, or boundary testing.

## Context and memory
- Keep user persona separate from per-contact facts and interaction history.
- Distinguish explicit facts, user-provided assumptions, model hypotheses, and unknowns.
- Retrieve only the current contact's relevant history.
- Use user feedback to improve preferences only after explicit feedback; do not silently turn guesses into facts.

## Multimodal and online learning roadmap
1. Image input: OCR plus image description; preserve source and confidence.
2. Video input: user-selected video, sampled key frames, subtitle extraction, and speech transcription.
3. Online video research: user-initiated search; prefer accessible captions/transcripts, retain source URLs and publication context, and do not bypass access controls.
4. Knowledge cards: extract strategy, evidence, applicability, limitations, and source; require user confirmation before saving to the local knowledge base.

## Quality gates
- A direct question must receive a direct answer before a follow-up.
- Generated replies must reference the latest message's actual content.
- Unknown personal facts must be requested or represented with explicit alternatives/placeholders.
- Test against diverse Chinese conversations, including direct questions, invitations, distress, boundaries, teasing, ambiguous replies, and multi-turn callbacks.
- Do not claim image/video/web-learning support until those flows are implemented and tested on device.
