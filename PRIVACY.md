# Privacy

DeepSeek Archive Android is an offline reader.

- It does not log in to DeepSeek or any other account.
- It does not scrape or modify online conversations.
- It does not send chat content, diagnostics, or usage data to a server.
- The APK does not declare the `INTERNET` permission.
- Original JSON exports are opened read-only.
- Imported text and search indexes are stored in a private SQLite database.
- Image/file bodies are read on demand from the user-selected export folder and
  are not copied into the database.
- Android private data can be cleared inside the app or by uninstalling it.

Diagnostic reports exclude chat text, account names, conversation titles, phone
numbers, email addresses, and user identifiers.

Never commit real `user.json`, `chat_session_index.json`, `chat_sessions/`,
`*_files/` directories, databases, screenshots containing conversations, or
diagnostic reports from personal devices.

