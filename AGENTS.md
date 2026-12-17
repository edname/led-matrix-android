# Rules for AI coding agents

## Before starting

- Read [`docs/README.md`](docs/README.md) and [`docs/status.md`](docs/status.md) first, then the documents relevant to the task.

## Public repository

- This repository is public. Everything committed — code, comments, docs, commit messages, UI strings — is **English only**.
- Never commit:
  - the vendor APK, its unpacked or decompiled code, or code extracted from it;
  - BLE capture logs (HCI snoop logs, script output logs);
  - signing keys, keystores or certificates;
  - personal paths (e.g. home directories), IP addresses, device serials / BLE names / MAC or CoreBluetooth addresses, or other personal data. Write device names as `YSxxxxxxxxxx`.
- Do not reproduce secrets found in the vendor app (`app_key`, `MD5_key`, tokens).

## Working order

1. Vendor app and BLE protocol analysis and documentation.
2. Test tool (`tools/`), verified against the real device.
3. Only then the end-user app (`android/`).

## Evidence

- Keep these separate and label them in the docs:
  - **verified on hardware** — tested with the real device;
  - **static analysis** — derived from the vendor app's code only;
  - **observed** — what the owner reported seeing on the matrix or in the vendor app.
- A hypothesis is not a fact until verified; newer verified results replace older hypotheses.

## Vendor APK

- The vendor APK and anything downloaded are untrusted. Keep them in local, git-ignored folders (`apk/`), **never run or install them**, analyse only statically (`jadx`, `apktool`).

## After each stage

- Update [`docs/status.md`](docs/status.md): what was done, what was verified, open questions, next steps.
