# Security Policy

## Sensitive files

Never commit:

- signing keystores or passwords;
- `local.properties`, SDK paths, or Gradle user directories;
- `user.json`, `conversations.json`, `chat_sessions/`, `*_files/`, or databases;
- screenshots, logs, or diagnostic reports containing personal conversations.

Markdown containing formulas is rendered in a local WebView with JavaScript
enabled, network loading blocked, and script/event-handler sanitisation before
formula replacement. Formula input has KaTeX `trust` disabled.

## Reporting

Report security or privacy issues privately to the maintainers rather than
posting personal data or exploit details in a public issue.

