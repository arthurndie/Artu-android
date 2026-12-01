package com.hfatech.artu

/** Skills that ship with Artu for Android (more come, signed, from the HFA Skills Store). */
object BuiltInSkills {
    val ALL: Map<String, Pair<String, String>> = linkedMapOf(
        "organize_files" to ("Tidy a folder (Download, Pictures…) into sub-folders by type, letter or date, or a numbered order" to """
Use the organize_files tool: it previews, asks the owner, never deletes and can be undone.
1. Call organize_files(folder, group=…) WITHOUT apply: you get a preview (group: type, letter, date, extension).
2. Tell the owner in one sentence what will happen (how many files, which folders).
3. Call again with apply=true. The owner confirms on the card or by voice.
4. Report how many files moved. If the owner regrets it: undo_changes (or organize_files folder="undo").
Only the files directly in that folder are touched; sub-folders stay as they are.""".trim()),
        "screen_tasks" to ("Doing things inside any app by reading the screen and tapping (search in an app, download, change an app setting)" to """
This needs Artu's accessibility service (if a tool says it is off, tell the owner how to switch it on).
1. open_app the app, then wait_for a word you expect on its first screen.
2. read_screen: you get the visible texts and buttons with numbers.
3. tap(text=…) or tap(number=…) the right element; type_text(text=…, field=…) into a search box; scroll when needed.
4. read_screen again after EVERY step to check that the screen changed as expected; if not, try once another way.
5. Never type passwords, PIN codes or card numbers, and never operate banking, mobile-money or password apps.
6. Anything that sends, pays, deletes or installs: ask the owner first (ask_user or the tool's own confirm).
Example "open Telegram, search for an anime and download it": open_app Telegram → tap the search icon → type_text the
name → read_screen → tap the best result → read_screen → tap the download / file → tell the owner where it is saved.""".trim()),
        "whatsapp_message" to ("Send a WhatsApp, Telegram or SMS message to a contact" to """
Use send_message(app, to, text): it finds the contact, shows the owner the exact message and asks first.
- WhatsApp opens the chat with the text ready; if Artu's accessibility service is on, the Send button is pressed after the
  owner's yes; otherwise tell the owner to press Send.
- SMS is sent directly when the SMS permission is given, else the SMS app opens with the text ready.
- If two contacts match, ask which one (ask_user). Write the message in the language the owner used.""".trim()),
        "admission_letter" to ("Formal letters (admission request, application, complaint, rent) written as Word documents" to """
Use word_doc create with font "Times New Roman", size 12. Layout, one block per paragraph: sender's name and address,
date, recipient (title + institution), subject line in capitals, "Dear Sir/Madam," (or "Madame, Monsieur,"), body
(3 short paragraphs), "Yours faithfully," ("Veuillez agréer…" in French), sender's name.
If a detail is missing use a clear placeholder in square brackets, like [Student full name], and tell the owner which
placeholders to fill. Save with a descriptive name, e.g. Admission_Letter.docx, then the owner can Open or Share it.""".trim()),
        "install_apps" to ("Install or remove apps safely" to """
Prefer the Play Store: open_url "https://play.google.com/store/search?q=NAME&c=apps" and let the owner tap Install.
An APK file only from the publisher's own website: download_file it, then install_apk — Android's own installer opens and
the owner decides. Never install cracked or modified apps. Removing: uninstall_app (Android asks the owner).""".trim()),
    )
}
