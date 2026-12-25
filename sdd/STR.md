# System Test Report (STR) — gustav_voice_code_android

The result of the last test run of the project. The document has no history: each update replaces its full content.

## 1. Test run

| Item | Value |
| --- | --- |
| Commit | a1ca5d1861f9 + changes |
| Version of the app | 0.6.1 |
| Date of the test run | 2026-12-25 |

## 2. Results

Tests passed: 284

- 259 tests on the JVM: the modules `core`, `transport`, `background` and `ui`.
- 18 test cases of the design tool: the 16 tests of `test_design`.
- 7 checks: the Gradle tasks `staticAnalysis`, `moduleChecks`, `manifestCheck` and `secondUiCheck`, mypy on `tests/roundtrip/`, mypy on `design/src/` and `tests/design/`, and the check of the design.

### 2.1 Failed tests

None.

### 2.2 Skipped tests

| Test | Reason |
| --- | --- |
| M-01 to M-07, M-09 to M-21 | Manual tests. They need the target device and the service. |
| `tests/roundtrip/roundtrip.py` | The measuring program of M-07. It needs the target device and the LiveKit server. |
| Workflow `tests.yml` | It runs only in GitHub Actions. |
| The integration test with the service | The test is not written. |

## 3. Line coverage

The automatic tests of `run.sh test` gave these values. The project value has the lines of the seven modules and of the design tool.

| Scope | Line coverage |
| --- | --- |
| Project | 76 % |
| `core` | 98 % |
| `theme` | 99 % |
| `background` | 100 % |
| `ui` | 94 % |
| `transport` | 56 % |
| `app` | 0 % |
| `car_projection` | 0 % |
| Design tool `design/` | 71 % |
