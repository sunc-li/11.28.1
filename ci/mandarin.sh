#!/usr/bin/env bash
# Reproducible build inputs only. No downloads inside the app.
set -euo pipefail
mkdir -p app/src/main/assets/mandarin
cd app/src/main/assets/mandarin
fetch(){
    curl --fail --silent --show-error -L --retry 3 --max-time 180 "$2" -o "$1"
    echo "$3  $1" | sha256sum --check
}
hf=https://huggingface.co/uezo/maid-k2-3481-tiny-voca/resolve/87afe045b02750fa9777017bde74c116b662bf03
ort=https://raw.githubusercontent.com/microsoft/onnxruntime/v1.24.3
fetch K2-NOTICE "$hf/licenses/K2-NOTICE" 4299006b5904b59ac2d798581af2fcdb1cddac0767fd0dfd4de27d589e84deac
fetch LICENSE "$hf/LICENSE" cfc7749b96f63bd31c3c42b5c471bf756814053e847c10f3eb003417bc523d30
fetch NOTICE "$hf/NOTICE" 3fbfdd6e973f4d19da6bd79ca6466ec2901a1fee861ee6e02fb7d5866fd3debb
fetch cmu_arctic.txt "$hf/licenses/cmu_arctic.txt" bfa771420e5ae579cd4acdfd6e70f57e89aa05978665c843c72896fcde77aa5c
fetch config.json "$hf/zh/onnx/config.json" 1d853d8580522bef53a5617b7e82c50dc4cc014816de4e8ac8504fba6e274d41
fetch fp32.onnx "$hf/zh/onnx/fp32.onnx" a18e88d7793f1b7b22a5622f1b54829c617a49e03209822941e0fcd768a4bcc2
fetch ort-LICENSE "$ort/LICENSE" 2f07c72751aed99790b8a4869cf2311df85a860b22ded05fa22803587a48922c
fetch ort-ThirdPartyNotices.txt "$ort/ThirdPartyNotices.txt" 0e07b95f3a8d6230037707c5c4a2b554d12c4cb67369669ac255635528ffcee2
fetch tiny-voca-zh.txt "$hf/licenses/tiny-voca-zh.txt" cfc7749b96f63bd31c3c42b5c471bf756814053e847c10f3eb003417bc523d30
