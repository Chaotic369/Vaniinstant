# Fix: Gemini intelligence, voice, whole-phrase actions

- On-device / Android modes: restored Gemini reasoning and spoken replies from vani-fixed
  (and the Speak replies, Cloud transcription and Offline only settings).
- Offline shortcuts (message, create-folder workflow) now run only when Offline only is on
  or no Gemini key is saved. The blunt "tap X" / "open url" shortcuts were removed.
- Gemini Live: stays silent until all parts of a request are done; waits at least 0.8 s
  of silence (non-instant); drops any speech queued before an action starts.
- New: Settings > Gemini voice (8 voices; applies at next Live start).
- Tap/scroll/node code in executor/ is identical to vani-fixed and was not edited.

Not compiled or device-tested.
