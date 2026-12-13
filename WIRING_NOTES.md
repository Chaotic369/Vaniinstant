# Smart tools 2-10: wired to voice (not compiled or run on a phone)

Eleven new voice tools, declared in Triggers.kt and handled by executor/SmartTools.kt:
smart_cleanup, photos, file_search, organizer, contact_groups, contact_notes, clipboard_history, app_control, call_stats, block_number, delete_texts.

Android glue (executor/SmartAndroid.kt): ClipWatcher (clipboard history), OrganizerWatcher (folder watcher), AppInventory (sizes and last use), ScreenerRole + VaniCallScreener (call blocking).
Other edits: FileTools (opsOrNull, shareFiles), VaniApp (starts the watchers), VaniAccessibilityService (remembers selected text for clipboard history),
InstantStream / FastPaths / LocalLive (new tools registered), personal/AndroidManifest.xml (REQUEST_DELETE_PACKAGES + call screening service).

Things to switch on once on the phone: All files access (cleanup, photos, search, organizer), Usage access (app sizes, unused apps),
call screening role (Android asks on the first block), Notification/Contacts/SMS/Call log permissions as before.

Limits Android imposes: cache of other apps cannot be cleared silently (the storage page opens); texts can only be deleted if Vani is the default messaging app;
group messages are SMS only; the organizer and clipboard history work while Vani is running.
