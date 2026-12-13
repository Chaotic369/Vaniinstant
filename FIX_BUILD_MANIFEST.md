# Fix: "app/src/main/AndroidManifest.xml not found"

**Cause:** the GitHub repo was incomplete. The project zip has the manifest, but the repo
did not have all the files (vani/gradle.properties and vani/app/dev-signing.jks were
also absent from the build log listing). Likely a partial upload.

**Fix:** added `.github/workflows/unpack.yml`. Upload the project zip to the repo root;
it unpacks the files, commits them, deletes the zip and starts "Build APK".

**App code:** unchanged.
