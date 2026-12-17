# Changelog

## Android 0.3.0-probe

- Added full support for the 2026 DeepSeek export layout:
  `chat_session_index.json + chat_sessions/*.json + *_files/`.
- Added official `FILE`, `THINK`, `TOOL_SEARCH`, `TOOL_OPEN`,
  `TOOL_IMAGE_SEARCH`, `READ_LINK`, and `TEMPLATE_RESPONSE` parsing.
- Added Markwon/CommonMark rendering for headings, emphasis, lists, code,
  blockquotes, tables, and strikethrough.
- Added offline marked + KaTeX rendering for `\(...\)`, `\[...\]`, `$...$`,
  and `$$...$$` without a GPL formula dependency.
- Added image thumbnails/full-screen preview and attachment/text preview.
- Added SAF attachment URI resolution and persisted read permission usage.
- Kept the monochrome white/black themes and responsive sidebar.

## Android 0.2.0-probe

- Added slide-out sidebar and persistent wide-screen sidebar.
- Added `@Xu QunYi` to copyright and attribution surfaces.

## Android 0.1.0-probe

- First Compose, SQLite/FTS5, streaming importer feasibility build.

