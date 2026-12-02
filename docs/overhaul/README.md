# 2.1 overhaul: UX, reliability and release engineering

Working record for the 2.1 cycle (baseline: v2.0.0). The plan came from the owner's brief: UX and navigation polish, a better
reader, faster scanning, a hunt for hidden bugs, and an automatic release pipeline. Phases ran back to back without gates
because the owner asked for the whole cycle in one go; every claim below says how it was checked.

| File | Contents |
|---|---|
| [PROJECT_STATE.md](PROJECT_STATE.md) | What is done, in progress and deferred, with how each item was verified |
| [DECISIONS.md](DECISIONS.md) | Choices made, alternatives, and the reason |
| [TEST_MATRIX.md](TEST_MATRIX.md) | Feature by feature: what was tested, how (unit, emulator, static review) and the result |
| [DEVICE_TEST_CHECKLIST.md](DEVICE_TEST_CHECKLIST.md) | What the owner runs on the Pixel 8 Pro for nightly 2, with emulator results beside each row |
| [NEXT_CYCLE.md](NEXT_CYCLE.md) | The hardening and completion plan after nightly 2: order, acceptance bars, UX audit status |
| [audits/](audits/) | The three independent Codex reviews (ID card flow, UX, reliability) with their original findings |
| [../release/RELEASING.md](../release/RELEASING.md) | The release pipeline and the patch policy |

Status labels used throughout: **implemented** (code merged), **unit-tested**, **emulator-verified**, **reviewed** (independent Codex
review) and **needs phone** (cannot be judged on an emulator: real camera, real PDFs from the owner's providers, TalkBack).
