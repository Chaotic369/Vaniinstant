# Fix: media play/stop, rules and memory (from the Live chat log)

Causes found in the log, and what changed:

1. "NEVER stop" / "NEVER media" rules blocked the user's own stop/play (RuleGuard.blocked matched any substring of the tool call).
   Now: whole words only; core control words (stop, play, pause, media, next, ...) can never be the subject of a NEVER rule, and
   remember_rule refuses to save one.
2. Play then pause by itself: play sent PLAY_PAUSE after only 400 ms, toggling the player straight back; Gemini also called
   play_pause twice. Now: play/pause wait for the audio state (up to 1.5 s), use the player's own MediaSession when Notification
   access is on, PLAY_PAUSE is only a last resort, and a second toggle within 1.2 s is ignored. The tool text tells Gemini to use play/pause/stop.
3. Gemini talked after media commands. Now media controls are silent by default (beep only) unless a rule says "speak after media".
4. New MediaFast: "प्ले", "स्टॉप", "पॉज", "गाना रोको", "gana chalu karo", "next song" run locally from the transcript, no model, beep only.
   Only whole short sentences match, so "play sway" and "stop the timer" still go to Gemini.
5. forget_rule "all" is refused unless the user said all/सब/everything. Near-identical rules replace each other instead of piling up.
6. The microphone uses MIC instead of VOICE_COMMUNICATION while music plays, so starting to listen does not pause the music on phones that treat a call-type mic as a call.

Tested: RuleGuard and MediaFast compiled with kotlinc and 22 checks pass (MediaRulesTest.kt added).
Not compiled as an Android app or device-tested: SystemControl.kt and Triggers.kt edits.

# Added: phone contacts + file manager by voice

New Gemini tools (declared in Triggers.kt, run on the phone, no screen taps):
- `contacts` (ContactOps.kt): find, add, edit name/number/email/company/note/nickname, add_number, remove_number, delete (undo restores), favorite, duplicates, merge, list, open.
  Every change is read back from the contacts database and reported as VERIFIED or UNCONFIRMED. Needs the Contacts permission (READ + WRITE_CONTACTS added to the manifest).
- `files` (FileOps.kt + FileTools.kt): list, info, storage, biggest, recent, find, read, mkdir, create/write/append, rename, copy, move, delete, trash, restore,
  empty_trash, undo, zip, unzip, duplicates, delete_duplicates, open, share. Works on many files by pattern/age/size.
  Safety: confined to phone storage; deletes go to a .VaniTrash folder; moves/copies never overwrite; bulk actions ask first (CONFIRM) and need confirmed=true;
  unzip refuses unsafe paths. Needs "All files access" (the app already declares it; Vani opens that page if it is off).
- Share goes through FileProvider (VaniShareProvider, share_paths.xml, provider added to the manifest).
Tested: FileOps compiled with kotlinc and run on a temp folder (30+ checks, FileOpsTest.kt added). ContactOps/FileTools use Android APIs and are
syntax-checked only; they are not compiled as an app or tried on a phone.
