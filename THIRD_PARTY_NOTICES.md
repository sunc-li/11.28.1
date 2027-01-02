# Third-party notices

## Qwen3-0.6B INT4 (LiteRT-LM)
- Upstream: https://huggingface.co/Qwen/Qwen3-0.6B
- Conversion repository: https://huggingface.co/litert-community/Qwen3-0.6B-int4
- Exact source revision: 6aa2daf8aba4aa456797fb8040b36a3948bcfda7
- Artifact: qwen3_0.6b_nothink_q4_block32_ekv1280.litertlm
- SHA256: 2df6821ec12702dafd33915e7a1a1adc7c4b053f3672fd9555dfaf3a114c4139
- License: Apache License 2.0. Full license text is packaged alongside the weights in the complete APK.

The complete Android CI APK includes the unchanged model asset, copied and verified into app-private storage on first launch. No network is needed to prepare or use it; the optional manual model import and opt-in cloud enhancement remain separate. The model is a compact baseline, not evidence of device performance or conversation quality.


### Vosk
Vosk Android 0.3.75 and Mandarin model `vosk-model-small-cn-0.22`, Alpha Cephei, Apache License 2.0. Model source: https://alphacephei.com/vosk/models ; code: https://github.com/alphacep/vosk-api . The original model archive is bundled unchanged and hash-pinned. See assets/models/LICENSE.txt.

### On-device vision
Google ML Kit Chinese Text Recognition and bundled Image Labeling are used via their official Android libraries, subject to their applicable terms. Labels are coarse evidence, not inferred identity or emotion. https://developers.google.com/ml-kit/vision/image-labeling/android

## Offline Mandarin fallback

This build includes the unmodified Mandarin FP32 weights and symbol configuration of
AI Maid K2-3481 for Tiny Voca, copyright 2026 uezo, under Apache License 2.0.
https://huggingface.co/uezo/maid-k2-3481-tiny-voca/tree/87afe045b02750fa9777017bde74c116b662bf03
The Android frontend uses system ICU and a Kotlin adaptation of the Tiny Voca Mandarin
token mapping. No training data, Python frontend or reference recordings are packaged.
ONNX Runtime Android 1.24.3 is distributed under the MIT license.
See assets/mandarin/ in the APK for LICENSE, NOTICE, K2-NOTICE, tiny-voca-zh.txt,
cmu_arctic.txt, ort-LICENSE and ort-ThirdPartyNotices.txt. Prepare assets at build time
with bash ci/mandarin.sh from the root, then copy this notice to assets/models/NOTICE.md.
