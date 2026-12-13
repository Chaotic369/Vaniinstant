# Improved: file management (executor/FileOps.kt, tool text in Triggers.kt, tests in FileOpsTest.kt)

- Select by kind: pattern `type:images|videos|audio|pdf|docs|archives|apks` (with older_days / min_mb), e.g. "delete videos older than 30 days".
- Bug fixed: moving or copying a folder into a sibling whose name starts the same ("foo" into "foobar") was refused.
- Bug fixed: zipping a folder that will contain the zip put the zip inside itself.
- Zip: two items with the same name no longer crash the zip.
- Unzip: stops and removes the partial folder if the zip is too big for the free space or holds over 20000 files.
- Trash: items older than 30 days are removed automatically on the next delete, so deleted files cannot fill the phone.
- Storage / biggest / recent now say when the storage was too large to scan fully.
- Reading a binary file is refused with a clear message instead of returning garbage.

Not compiled or run (no Kotlin compiler here); three tests added in FileOpsTest.kt.
