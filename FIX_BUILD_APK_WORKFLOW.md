# Fix: "workflow build-apk.yml not found on the default branch"

**Cause:** unpacking deliberately skips `.github` (the Actions token cannot change
workflow files), and this repo did not already have `build-apk.yml`.

**Fix:** create `.github/workflows/build-apk.yml` by hand in GitHub. Committing it
starts the build. No need to upload the zip again.

**App code:** unchanged.
