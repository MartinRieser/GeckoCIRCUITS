# Contributing to GeckoCIRCUITS

Thank you for your interest in contributing!

For the full contributing guide, including development setup, code architecture, and PR process, see our **[Contributing Guide](https://martinrieser.github.io/GeckoCIRCUITS/resources/contributing/)** (or [`docs/resources/contributing.md`](docs/resources/contributing.md)).

## Quick Start

```bash
git clone https://github.com/MartinRieser/GeckoCIRCUITS.git
cd GeckoCIRCUITS

# Build backend modules
mvn clean package -DskipTests

# Run unit tests
mvn test
npm --prefix frontend test
npm --prefix frontend run lint
```

## Local Pre-Push Checks

Install the version-controlled Git `pre-push` hook so matching GitHub Actions checks run automatically before every push:

```powershell
# Windows (PowerShell)
powershell -ExecutionPolicy Bypass -File scripts/install-git-hooks.ps1
```

```bash
# Linux / macOS
sh scripts/install-git-hooks.sh
```

You can also run the same check runner manually at any time:

```bash
python scripts/check-ci.py --changed
python scripts/check-ci.py --full
```

Emergency bypass for a single push: `git push --no-verify` (or `GECKO_SKIP_PRE_PUSH=1 git push`).

## Questions?

Open a [GitHub Issue](https://github.com/MartinRieser/GeckoCIRCUITS/issues) or [Discussion](https://github.com/MartinRieser/GeckoCIRCUITS/discussions).
