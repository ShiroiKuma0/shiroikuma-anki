#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Fork: generates the colour ROLE table of 白い熊 暗記 from the one table below.

Run from the repository root:  python3 tools/shiroikuma/gen_roles.py
Then run  ./gradlew ktlintFormat  — the committed SkRoleTable.kt is the formatted one.

Writes
  AnkiDroid/src/main/java/com/ichi2/anki/shiroikuma/chrome/SkRoleTable.kt   the enum and its defaults
  AnkiDroid/src/main/res/values/sk_roles.xml      one colour resource and one label per role
  AnkiDroid/src/main/res/values/sk_theme.xml      the overlay pointing theme attributes at roles
  AnkiDroid/src/main/res/values-ja/sk_roles.xml   the Japanese label of every section and role

A role's default is one of
  "#AARRGGBB"            a literal (only the two primaries and the colours that carry meaning)
  ("=", ROLE)            another role
  ("=", ROLE, alpha)     another role at that alpha
  ("mix", fraction)      that far from BACKGROUND to ACCENT, opaque
"""
import os

# key, label, Japanese label, heading and chip icon, what kind of thing the section is (its colour).
# The order is the default order of the UI page: "App language" first, and no two neighbours of
# one kind. "language", "eximport" and "maintenance" hold no role.
SECTIONS = [
    ("language", "App language", "アプリの言語", "GLOBE", "WORDS"),
    ("eximport", "Export / Import", "エクスポート / インポート", "EXPORT", "REACH"),
    ("foundation", "Foundation", "基本", "PALETTE", "BASE"),
    ("text", "Text and icons", "文字とアイコン", "TEXT", "WORDS"),
    ("buttons", "Buttons", "ボタン", "KEYCAP", "CONTROLS"),
    ("dialogs", "Dialogs", "ダイアログ", "COPY", "REACH"),
    ("switches", "Switches", "スイッチ", "TOGGLE", "CONTROLS"),
    ("menus", "Menus", "メニュー", "LIST", "REACH"),
    ("marks", "Check boxes and radio buttons", "チェックボックスとラジオボタン", "CHECK", "CONTROLS"),
    ("lists", "Lists", "リスト", "LAYERS", "FRAME"),
    ("fields", "Text fields", "入力欄", "EDIT", "WORDS"),
    ("bars", "Bars", "バー", "DEVICE", "FRAME"),
    ("deck", "Deck list", "デッキ一覧", "BOOK", "BASE"),
    ("drawer", "Navigation drawer", "ナビゲーションドロワー", "LEFT", "FRAME"),
    ("study", "Study screen", "学習画面", "PLAY", "BASE"),
    ("browser", "Card browser", "カードブラウザ", "EYE", "FRAME"),
    ("filters", "Filters", "絞り込み", "FILTER", "CONTROLS"),
    ("settings", "Settings screens", "設定画面", "SLIDERS", "BASE"),
    ("sheets", "Sheets and messages", "シートとメッセージ", "INFO", "FLASH"),
    ("pages", "Web pages", "ウェブページ", "CODE", "WORDS"),
    ("maintenance", "Maintenance", "メンテナンス", "RESET", "WARNING"),
]
KINDS = ["BASE", "CONTROLS", "WORDS", "FRAME", "REACH", "WARNING", "FLASH"]

Y, K = "#FFFFFF00", "#FF000000"
R = lambda role, a=None: ("=", role) if a is None else ("=", role, a)
ROLES = [  # NAME, preference key, section, label, default
    ("BACKGROUND", "sk_background", "foundation", "Background", K),
    ("ACCENT", "sk_accent", "foundation", "Accent", Y),
    ("TEXT", "sk_text", "foundation", "Text", R("ACCENT")),
    ("NOTE", "sk_note", "foundation", "Explanations (dim gold)", ("mix", 0.785)),

    ("TEXT_SECONDARY", "sk_text_secondary", "text", "Secondary text", R("NOTE")),
    ("TEXT_HINT", "sk_text_hint", "text", "Hints", ("mix", 0.55)),
    ("TEXT_DISABLED", "sk_text_disabled", "text", "Disabled text", R("TEXT", 0.38)),
    ("HEADING", "sk_heading", "text", "Headings", R("ACCENT")),
    ("LINK", "sk_link", "text", "Links", R("ACCENT")),
    ("TEXT_SELECTION", "sk_text_selection", "text", "Text selection", R("ACCENT", 0.35)),
    ("ICON", "sk_icon", "text", "Icons", R("ACCENT")),
    ("ICON_ACTIVE", "sk_icon_active", "text", "Icons, active", R("ACCENT")),
    ("ERROR", "sk_error", "text", "Errors", "#FFFF0000"),
    ("ON_ACCENT", "sk_on_accent", "text", "Text on an accent ground", R("BACKGROUND")),

    ("PILL_FRAME", "sk_pill_frame", "buttons", "Frame", R("ACCENT")),
    ("PILL_TEXT", "sk_pill_text", "buttons", "Label", R("ACCENT")),
    ("PILL_GROUND", "sk_pill_ground", "buttons", "Ground", "#00000000"),
    ("DELETE", "sk_delete", "buttons", "Buttons that delete", "#FFFF0000"),
    ("FAB_FRAME", "sk_fab_frame", "buttons", "Floating button, ring", R("ACCENT")),
    ("FAB_ICON", "sk_fab_icon", "buttons", "Floating button, icon", R("ACCENT")),
    ("FAB_GROUND", "sk_fab_ground", "buttons", "Floating button, ground", R("BACKGROUND")),

    ("DIALOG_GROUND", "sk_dialog_ground", "dialogs", "Background", R("BACKGROUND")),
    ("DIALOG_FRAME", "sk_dialog_frame", "dialogs", "Frame", R("ACCENT")),
    ("DIALOG_TITLE", "sk_dialog_title", "dialogs", "Title", R("TEXT")),
    ("DIALOG_TEXT", "sk_dialog_text", "dialogs", "Text", R("TEXT")),
    ("DIALOG_BUTTON_TEXT", "sk_dialog_button_text", "dialogs", "Button label", R("PILL_TEXT")),
    ("DIALOG_BUTTON_FRAME", "sk_dialog_button_frame", "dialogs", "Button frame", R("PILL_FRAME")),
    ("DIALOG_MARK", "sk_dialog_mark", "dialogs", "Check boxes and radio buttons", R("MARK_ON")),
    ("DIALOG_DELETE", "sk_dialog_delete", "dialogs", "Buttons that delete", R("DELETE")),
    ("FILE_SURROUND", "sk_file_surround", "dialogs", "File dialog, behind the panel", R("BACKGROUND", 0.7)),
    ("FILE_GROUND", "sk_file_ground", "dialogs", "File dialog, ground", R("BACKGROUND")),
    ("FILE_FRAME", "sk_file_frame", "dialogs", "File dialog, frame", R("ACCENT")),
    ("FILE_TITLE", "sk_file_title", "dialogs", "File dialog, title", R("TEXT")),
    ("FILE_INFO", "sk_file_info", "dialogs", "File dialog, explanations", R("NOTE")),
    ("FILE_SAVE", "sk_file_save", "dialogs", "File dialog, saving", "#FFFF8000"),
    ("FILE_DIRECTORY", "sk_file_directory", "dialogs", "File dialog, directories", "#FF0066FF"),
    ("FILE_OPEN", "sk_file_open", "dialogs", "File dialog, opening a file", "#FF00B0FF"),
    ("FILE_BOX_FRAME", "sk_file_box_frame", "dialogs", "File dialog, frames of boxes", ("mix", 0.7)),
    ("FILE_ROW_LINE", "sk_file_row_line", "dialogs", "File dialog, thin line between entries", ("mix", 0.3)),
    ("FILE_GRIP", "sk_file_grip", "dialogs", "File dialog, scroll grip at the right edge of a long list", R("ACCENT")),
    ("FILE_DIM", "sk_file_dim", "dialogs", "File dialog, files that stand back", ("mix", 0.55)),
    ("FILE_MARK", "sk_file_mark", "dialogs", "File dialog, marked file", R("ACCENT")),
    ("FILE_TOOL", "sk_file_tool", "dialogs", "File dialog, tools", R("ACCENT")),
    ("FILE_DIVIDER", "sk_file_divider", "dialogs", "File dialog, dividers", ("mix", 0.7)),
    ("FILE_NAME", "sk_file_name", "dialogs", "File dialog, icon of the file name", "#FF00B0FF"),
    ("FILE_SIGN_NAME", "sk_file_sign_name", "dialogs", "File search, the sign of Name", "#FFFF3D7F"),
    ("FILE_SIGN_REGEX", "sk_file_sign_regex", "dialogs", "File search, the sign of Regular expression", "#FFFF8000"),
    ("FILE_HELP", "sk_file_help", "dialogs", "File search, icon: how to search", "#FF0066FF"),
    ("FILE_WARNING", "sk_file_warning", "dialogs", "File dialog, storage nearly full", R("ERROR")),
    ("SHARE_COUNT", "sk_share_count", "dialogs", "Share dialog, floating count", "#FFC8C800"),
    ("SHARE_COUNT_GROUND", "sk_share_count_ground", "dialogs", "Share dialog, ground around the count", R("DIALOG_GROUND")),
    ("SHARE_GRIP", "sk_share_grip", "dialogs", "Share dialog, scroll grip", R("ACCENT")),
    ("SHARE_LINE", "sk_share_line", "dialogs", "Share dialog, line of the scroll bar", ("mix", 0.2)),
    ("SHARE_TILE", "sk_share_tile", "dialogs", "Share target editor, frames of icons and swatches", ("mix", 0.55)),
    ("SHARE_CAUTION", "sk_share_caution", "dialogs", "Share target editor, note on a protected contact", "#FFFF8000"),

    ("SWITCH_ON", "sk_settings_toggle_color", "switches", "On", R("ACCENT")),
    ("SWITCH_OFF", "sk_switch_off", "switches", "Off", ("mix", 0.55)),

    ("MARK_ON", "sk_mark_on", "marks", "Chosen", R("ACCENT")),
    ("MARK_OFF", "sk_mark_off", "marks", "Not chosen", ("mix", 0.55)),

    ("MENU_GROUND", "sk_popup_ground", "menus", "Background", R("BACKGROUND")),
    ("MENU_FRAME", "sk_popup_frame", "menus", "Frame", R("ACCENT")),
    ("MENU_LABEL", "sk_popup_label", "menus", "Label", R("TEXT")),
    ("MENU_ROW_FRAME", "sk_popup_row_frame", "menus", "Row frame", R("ACCENT")),
    ("MENU_DIVIDER", "sk_popup_divider", "menus", "Divider", ("mix", 0.7)),
    ("ICON_CONNECT", "sk_icon_connect", "menus", "Icon: study, sync, connect", "#FF00A550"),
    ("ICON_MESSAGE", "sk_icon_message", "menus", "Icon: write, add, edit", "#FF0066FF"),
    ("ICON_CONTACT", "sk_icon_contact", "menus", "Icon: decks, notes, people", "#FF00B0FF"),
    ("ICON_SHARE", "sk_icon_share", "menus", "Icon: copy, share, export", "#FFFF8000"),
    ("ICON_VIEW", "sk_icon_view", "menus", "Icon: view, open, settings", R("ACCENT")),
    ("ICON_BLOCK", "sk_icon_block", "menus", "Icon: suspend, bury, block", "#FFFF3D7F"),

    ("LIST_DIVIDER", "sk_list_divider", "lists", "Divider", R("ACCENT", 0.2)),
    ("LIST_PRESSED", "sk_list_pressed", "lists", "Pressed row", R("ACCENT", 0.3)),
    ("LIST_SELECTED", "sk_list_selected", "lists", "Selected row", ("mix", 0.2)),
    ("LIST_SELECTED_TEXT", "sk_list_selected_text", "lists", "Selected row, text", R("TEXT")),
    ("CARD_GROUND", "sk_card_ground", "lists", "Card ground", R("BACKGROUND")),
    ("OUTLINE", "sk_outline", "lists", "Outlines", R("ACCENT")),
    ("OUTLINE_VARIANT", "sk_outline_variant", "lists", "Outlines, quiet", ("mix", 0.55)),

    ("FIELD_TEXT", "sk_field_text", "fields", "Text", R("TEXT")),
    ("FIELD_FRAME", "sk_field_frame", "fields", "Frame and underline", R("ACCENT")),

    ("TOOLBAR_GROUND", "sk_toolbar_ground", "bars", "Top bar, ground", R("BACKGROUND")),
    ("TOOLBAR_TITLE", "sk_toolbar_title_color", "bars", "Top bar, title", R("TEXT")),
    ("TOOLBAR_SUBTITLE", "sk_toolbar_subtitle_color", "bars", "Top bar, cards due", "#FF81D4FA"),
    ("TOOLBAR_ICON", "sk_toolbar_icon_color", "bars", "Top bar, icons", R("ACCENT")),
    ("STATUS_BAR", "sk_status_bar", "bars", "Status bar", R("TOOLBAR_GROUND")),
    ("NAVIGATION_BAR", "sk_navigation_bar", "bars", "Navigation bar", R("BACKGROUND")),
    ("BOTTOM_NAV_ACTIVE", "sk_bottom_nav_active", "bars", "Bottom bar, active item", R("ACCENT")),

    ("DRAWER_GROUND", "sk_menu_background", "drawer", "Background", R("BACKGROUND")),
    ("DRAWER_TEXT", "sk_menu_text_color", "drawer", "Text", R("TEXT")),
    ("DRAWER_ICON", "sk_menu_icon_color", "drawer", "Icons without a role", R("ACCENT")),
    ("DRAWER_SELECTED", "sk_menu_selected_color", "drawer", "Selected item", "#FFFFC107"),
    ("DRAWER_SELECTED_GROUND", "sk_menu_selected_background", "drawer", "Selected item, ground", "#FF332E00"),

    ("DECK_NAME", "sk_deck_name_color", "deck", "Deck names", R("TEXT")),
    ("DECK_DYNAMIC", "sk_deck_dynamic", "deck", "Filtered decks", "#FF03A9F4"),
    ("STUDIED_TODAY", "sk_studied_today_color", "deck", "Studied-today line", R("TEXT")),
    ("DECK_DETAIL_NAME", "sk_deck_detail_name_color", "deck", "Right pane, deck name", R("TEXT")),
    ("STUDY_BUTTON_TEXT", "sk_study_text_color", "deck", "Study button, label", R("PILL_TEXT")),
    ("STUDY_BUTTON_FRAME", "sk_study_border_color", "deck", "Study button, frame", R("PILL_FRAME")),
    ("STUDY_BUTTON_GROUND", "sk_study_background", "deck", "Study button, ground", R("BACKGROUND")),
    ("PANE_DIVIDER", "sk_pane_divider_color", "deck", "Pane divider", R("ACCENT")),
    ("COUNT_NEW", "sk_count_new", "deck", "New count", "#FF1E88E5"),
    ("COUNT_LEARN", "sk_count_learn", "deck", "Learning count", "#FFEF5350"),
    ("COUNT_REVIEW", "sk_count_review", "deck", "Review count", "#FF66BB6A"),
    ("COUNT_ZERO", "sk_count_zero", "deck", "Zero count", "#FF202020"),
    ("COUNT_BURIED", "sk_count_buried", "deck", "Buried count", "#FF616161"),

    ("ANSWER_GROUND", "sk_answer_ground", "study", "Answer area, ground", R("BACKGROUND")),
    ("SHOW_ANSWER_TEXT", "sk_show_answer_text", "study", "Show answer, label", R("PILL_TEXT")),
    ("EASE_AGAIN", "sk_ease_again", "study", "Again", "#FFEF9A9A"),
    ("EASE_HARD", "sk_ease_hard", "study", "Hard", "#FFFFCC80"),
    ("EASE_GOOD", "sk_ease_good", "study", "Good", "#FFC5E1A5"),
    ("EASE_EASY", "sk_ease_easy", "study", "Easy", "#FF80D8FF"),
    ("EASE_GROUND", "sk_ease_ground", "study", "Answer buttons, ground", R("BACKGROUND")),
    ("TIMER_MAX", "sk_timer_max", "study", "Timer at its limit", "#FFE57373"),

    ("ROW_SUSPENDED", "sk_row_suspended", "browser", "Suspended card", "#FFA8A634"),
    ("ROW_MARKED", "sk_row_marked", "browser", "Marked note", "#FF391080"),
    ("ROW_BURIED", "sk_row_buried", "browser", "Buried card", "#FF424242"),
    ("ROW_DUPLICATE", "sk_row_duplicate", "browser", "Duplicate", "#FF885555"),
    ("BROWSER_DIVIDER", "sk_browser_divider", "browser", "Divider", R("LIST_DIVIDER")),

    ("FILTER_COUNT_FOUND", "sk_filter_count_found", "filters", "Number found", R("ACCENT")),
    ("FILTER_COUNT_TOTAL", "sk_filter_count_total", "filters", "Number of all", R("NOTE")),
    ("FILTER_BASE", "sk_filter_base", "filters", "Fold button, “All”, “Clear”", R("ACCENT")),
    ("FILTER_BADGE_GROUND", "sk_filter_badge_ground", "filters", "Number on the fold button, ground", R("ACCENT")),
    ("FILTER_BADGE_TEXT", "sk_filter_badge_text", "filters", "Number on the fold button", R("BACKGROUND")),
    ("FILTER_PANEL_FRAME", "sk_filter_panel_frame", "filters", "Unfolded part, frame", R("ACCENT")),
    ("FILTER_PANEL_GROUND", "sk_filter_panel_ground", "filters", "Unfolded part, ground", R("BACKGROUND")),
    ("FILTER_HELP", "sk_filter_help", "filters", "Help line", R("NOTE")),
    ("FILTER_DROP_MARK", "sk_filter_drop_mark", "filters", "Mark where a carried chip may land", R("ACCENT")),
    ("SEARCH_KINDS", "sk_search_kinds", "filters", "Kinds, heading and “All”", "#FF0066FF"),
    ("SEARCH_KIND_PICTURES", "sk_search_kind_pictures", "filters", "Pictures", "#FF00B0FF"),
    ("SEARCH_KIND_VIDEOS", "sk_search_kind_videos", "filters", "Videos", "#FFFF3D7F"),
    ("SEARCH_KIND_AUDIO", "sk_search_kind_audio", "filters", "Audio", "#FFFF8000"),
    ("SEARCH_KIND_DOCUMENTS", "sk_search_kind_documents", "filters", "Documents", R("ACCENT")),
    ("SEARCH_KIND_ARCHIVES", "sk_search_kind_archives", "filters", "Archives", ("mix", 0.55)),
    ("SEARCH_KIND_APPS", "sk_search_kind_apps", "filters", "Apps", "#FFFF0000"),
    ("SEARCH_KIND_DIRECTORIES", "sk_search_kind_directories", "filters", "Directories", "#FFFFFFFF"),
    ("SEARCH_KIND_OTHER", "sk_search_kind_other", "filters", "Other files", "#FF9E9E9E"),
    ("SEARCH_CODES", "sk_search_codes", "filters", "Codes", R("ACCENT")),
    ("SEARCH_YEARS", "sk_search_years", "filters", "Years", "#FFFF8000"),
    ("SEARCH_TAGS", "sk_search_tags", "filters", "Tags and “Untagged”", "#FF00B0FF"),
    ("SEARCH_CHIP_TEXT", "sk_search_chip_text", "filters", "Text of a tag chip", R("TEXT")),
    ("SEARCH_CHIP_COUNT", "sk_search_chip_count", "filters", "Counts in the headings of results", R("NOTE")),
    ("SEARCH_GROUP_TEXT", "sk_search_group_text", "filters", "Heading of a group of results", R("ACCENT")),
    ("SEARCH_GROUP_ICON", "sk_search_group_icon", "filters", "Icon of a group of results", "#FF0066FF"),

    ("SETTINGS_TITLE", "sk_settings_title_color", "settings", "Titles", R("TEXT")),
    ("SETTINGS_SUMMARY", "sk_settings_summary_color", "settings", "Explanations", R("NOTE")),
    ("SETTINGS_ICON", "sk_settings_icon_color", "settings", "Icons without a role", R("ACCENT")),
    ("SETTINGS_SLIDER", "sk_settings_slider_color", "settings", "Sliders", R("ACCENT")),
    ("SETTINGS_HEADER", "sk_settings_header_color", "settings", "Screen headers", R("HEADING")),
    ("SECTION_BASE", "sk_section_base", "settings", "Section icon: the base, the app and its settings", R("ACCENT")),
    ("SECTION_CONTROLS", "sk_section_controls", "settings", "Section icon: controls", "#FF00A550"),
    ("SECTION_WORDS", "sk_section_words", "settings", "Section icon: words, written and read", "#FF00B0FF"),
    ("SECTION_FRAME", "sk_section_frame", "settings", "Section icon: the frame and its boxes", "#FF0066FF"),
    ("SECTION_REACH", "sk_section_reach", "settings", "Section icon: the app reaches out", "#FFFF8000"),
    ("SECTION_WARNING", "sk_section_warning", "settings", "Section icon: warning", "#FFFF0000"),
    ("SECTION_FLASH", "sk_section_flash", "settings", "Section icon: a brief flash", "#FFFF3D7F"),

    ("SHEET_GROUND", "sk_sheet_ground", "sheets", "Sheet, ground", R("BACKGROUND")),
    ("SHEET_FRAME", "sk_sheet_frame", "sheets", "Sheet, frame", R("ACCENT")),
    ("SNACK_GROUND", "sk_snack_ground", "sheets", "Message bar, ground", R("BACKGROUND")),
    ("SNACK_TEXT", "sk_snack_text", "sheets", "Message bar, text", R("TEXT")),
    ("SNACK_FRAME", "sk_snack_frame", "sheets", "Message bar, frame", R("ACCENT")),
    ("TOAST_GROUND", "sk_toast_ground", "sheets", "Toast and hint, ground", R("BACKGROUND")),
    ("TOAST_FRAME", "sk_toast_frame", "sheets", "Toast and hint, frame", R("ACCENT")),
    ("TOAST_TEXT", "sk_toast_text", "sheets", "Toast and hint, text", R("TEXT")),
    ("BADGE_WARNING", "sk_badge_warning", "sheets", "Badge, warning", "#FFFF8000"),
    ("BADGE_ERROR", "sk_badge_error", "sheets", "Badge, error", "#FFFF0000"),
    ("BADGE_TEXT", "sk_badge_text", "sheets", "Badge, text", R("BACKGROUND")),

    ("PAGE_GROUND", "sk_page_ground", "pages", "Background", R("BACKGROUND")),
    ("PAGE_TEXT", "sk_page_text", "pages", "Text", R("TEXT")),
    ("PAGE_ACCENT", "sk_page_accent", "pages", "Buttons and links", R("ACCENT")),
    ("PAGE_FRAME", "sk_page_frame", "pages", "Frames and dividers", ("mix", 0.55)),
]

# The Japanese label of every role. A role without one stops the generator.
JA = {
    "FILE_DIVIDER": "区切り線",
    "FILE_NAME": "ファイル名のアイコン",
    "FILE_SIGN_NAME": "検索：「名前」の記号",
    "FILE_SIGN_REGEX": "検索：「正規表現」の記号",
    "FILE_HELP": "検索：使い方のアイコン",
    "SHARE_COUNT": "共有：件数の表示", "SHARE_COUNT_GROUND": "共有：件数の背景",
    "SHARE_GRIP": "共有：スクロールのつまみ", "SHARE_LINE": "共有：スクロールバーの線",
    "SHARE_TILE": "共有先の編集：アイコンと色見本の枠", "SHARE_CAUTION": "共有先の編集：保護された連絡先の注意",
    "FILTER_COUNT_FOUND": "見つかった件数",
    "FILTER_COUNT_TOTAL": "全体の件数",
    "FILTER_BASE": "開閉ボタン、「すべて」、「解除」",
    "FILTER_BADGE_GROUND": "開閉ボタンの数字の地",
    "FILTER_BADGE_TEXT": "開閉ボタンの数字",
    "FILTER_PANEL_FRAME": "開いた部分の枠",
    "FILTER_PANEL_GROUND": "開いた部分の地",
    "FILTER_HELP": "説明の行",
    "FILTER_DROP_MARK": "運んだチップを置ける場所の印",
    "SEARCH_KINDS": "種類：見出しと「すべて」",
    "SEARCH_KIND_PICTURES": "画像",
    "SEARCH_KIND_VIDEOS": "動画",
    "SEARCH_KIND_AUDIO": "音声",
    "SEARCH_KIND_DOCUMENTS": "文書",
    "SEARCH_KIND_ARCHIVES": "アーカイブ",
    "SEARCH_KIND_APPS": "アプリ",
    "SEARCH_KIND_DIRECTORIES": "ディレクトリ",
    "SEARCH_KIND_OTHER": "その他のファイル",
    "SEARCH_CODES": "コード",
    "SEARCH_YEARS": "年",
    "SEARCH_TAGS": "タグと「タグなし」",
    "SEARCH_CHIP_TEXT": "タグのチップの文字",
    "SEARCH_CHIP_COUNT": "結果の見出しの件数",
    "SEARCH_GROUP_TEXT": "結果のグループの見出し",
    "SEARCH_GROUP_ICON": "結果のグループのアイコン",
    "BACKGROUND": "背景", "ACCENT": "アクセント", "TEXT": "文字", "NOTE": "説明文（くすんだ金色）",
    "TEXT_SECONDARY": "補助の文字", "TEXT_HINT": "ヒント", "TEXT_DISABLED": "無効な文字", "HEADING": "見出し",
    "LINK": "リンク", "TEXT_SELECTION": "文字の選択範囲", "ICON": "アイコン", "ICON_ACTIVE": "アイコン（有効時）",
    "ERROR": "エラー", "ON_ACCENT": "アクセント地の上の文字",
    "PILL_FRAME": "枠", "PILL_TEXT": "ラベル", "PILL_GROUND": "地", "DELETE": "削除するボタン",
    "FAB_FRAME": "フローティングボタンの輪", "FAB_ICON": "フローティングボタンのアイコン",
    "FAB_GROUND": "フローティングボタンの地",
    "DIALOG_GROUND": "背景", "DIALOG_FRAME": "枠", "DIALOG_TITLE": "タイトル", "DIALOG_TEXT": "文字",
    "DIALOG_BUTTON_TEXT": "ボタンのラベル", "DIALOG_BUTTON_FRAME": "ボタンの枠",
    "DIALOG_MARK": "チェックボックスとラジオボタン", "DIALOG_DELETE": "削除するボタン",
    "FILE_SURROUND": "ファイルダイアログの後ろ", "FILE_GROUND": "ファイルダイアログの地",
    "FILE_FRAME": "ファイルダイアログの枠", "FILE_TITLE": "ファイルダイアログのタイトル",
    "FILE_INFO": "ファイルダイアログの説明", "FILE_SAVE": "保存するとき",
    "FILE_DIRECTORY": "ディレクトリ", "FILE_OPEN": "ファイルを開くとき",
    "FILE_BOX_FRAME": "箱の枠", "FILE_ROW_LINE": "一覧の項目の間の線",
    "FILE_GRIP": "スクロールのつまみ",     "FILE_DIM": "選べないファイル", "FILE_MARK": "選んだファイルの枠",
    "FILE_TOOL": "ツールのアイコン", "FILE_WARNING": "空き容量の警告",
    "SWITCH_ON": "オン", "SWITCH_OFF": "オフ", "MARK_ON": "選択中", "MARK_OFF": "未選択",
    "MENU_GROUND": "背景", "MENU_FRAME": "枠", "MENU_LABEL": "ラベル", "MENU_ROW_FRAME": "行の枠",
    "MENU_DIVIDER": "区切り線", "ICON_CONNECT": "アイコン：学習、同期、接続",
    "ICON_MESSAGE": "アイコン：書く、追加、編集", "ICON_CONTACT": "アイコン：デッキ、ノート、人",
    "ICON_SHARE": "アイコン：コピー、共有、エクスポート", "ICON_VIEW": "アイコン：表示、開く、設定",
    "ICON_BLOCK": "アイコン：保留、延期、ブロック",
    "LIST_DIVIDER": "区切り線", "LIST_PRESSED": "押している行", "LIST_SELECTED": "選択中の行",
    "LIST_SELECTED_TEXT": "選択中の行の文字", "CARD_GROUND": "カードの地", "OUTLINE": "輪郭線",
    "OUTLINE_VARIANT": "輪郭線（控えめ）",
    "FIELD_TEXT": "文字", "FIELD_FRAME": "枠と下線",
    "TOOLBAR_GROUND": "上部バーの地", "TOOLBAR_TITLE": "上部バーのタイトル", "TOOLBAR_SUBTITLE": "上部バーの期日カード数",
    "TOOLBAR_ICON": "上部バーのアイコン", "STATUS_BAR": "ステータスバー", "NAVIGATION_BAR": "ナビゲーションバー",
    "BOTTOM_NAV_ACTIVE": "下部バーの選択中の項目",
    "DRAWER_GROUND": "背景", "DRAWER_TEXT": "文字", "DRAWER_ICON": "役割のないアイコン",
    "DRAWER_SELECTED": "選択中の項目", "DRAWER_SELECTED_GROUND": "選択中の項目の地",
    "DECK_NAME": "デッキ名", "DECK_DYNAMIC": "フィルターデッキ", "STUDIED_TODAY": "今日の学習の行",
    "DECK_DETAIL_NAME": "右ペインのデッキ名", "STUDY_BUTTON_TEXT": "学習ボタンのラベル",
    "STUDY_BUTTON_FRAME": "学習ボタンの枠", "STUDY_BUTTON_GROUND": "学習ボタンの地", "PANE_DIVIDER": "ペインの仕切り",
    "COUNT_NEW": "新規の数", "COUNT_LEARN": "学習中の数", "COUNT_REVIEW": "復習の数", "COUNT_ZERO": "ゼロの数",
    "COUNT_BURIED": "延期の数",
    "ANSWER_GROUND": "解答エリアの地", "SHOW_ANSWER_TEXT": "「解答を表示」のラベル", "EASE_AGAIN": "もう一度",
    "EASE_HARD": "難しい", "EASE_GOOD": "普通", "EASE_EASY": "簡単", "EASE_GROUND": "解答ボタンの地",
    "TIMER_MAX": "上限に達したタイマー",
    "ROW_SUSPENDED": "保留中のカード", "ROW_MARKED": "マーク付きのノート", "ROW_BURIED": "延期中のカード",
    "ROW_DUPLICATE": "重複", "BROWSER_DIVIDER": "区切り線",
    "SETTINGS_TITLE": "タイトル", "SETTINGS_SUMMARY": "説明文", "SETTINGS_ICON": "役割のないアイコン",
    "SETTINGS_SLIDER": "スライダー", "SETTINGS_HEADER": "画面の見出し",
    "SECTION_BASE": "セクションのアイコン：基本、アプリとその設定", "SECTION_CONTROLS": "セクションのアイコン：操作するもの",
    "SECTION_WORDS": "セクションのアイコン：言葉、書くものと読むもの", "SECTION_FRAME": "セクションのアイコン：枠組みとその区画",
    "SECTION_REACH": "セクションのアイコン：アプリからの働きかけ", "SECTION_WARNING": "セクションのアイコン：警告",
    "SECTION_FLASH": "セクションのアイコン：一瞬の表示",
    "SHEET_GROUND": "シートの地", "SHEET_FRAME": "シートの枠", "SNACK_GROUND": "メッセージバーの地",
    "SNACK_TEXT": "メッセージバーの文字", "SNACK_FRAME": "メッセージバーの枠",
    "TOAST_GROUND": "トーストとヒントの地", "TOAST_FRAME": "トーストとヒントの枠", "TOAST_TEXT": "トーストとヒントの文字",
    "BADGE_WARNING": "バッジ（警告）", "BADGE_ERROR": "バッジ（エラー）", "BADGE_TEXT": "バッジの文字",
    "PAGE_GROUND": "背景", "PAGE_TEXT": "文字", "PAGE_ACCENT": "ボタンとリンク", "PAGE_FRAME": "枠と区切り線",
}

# Theme attribute -> role. Upstream's own attributes and Material's; the overlay holds no value.
ATTRS = [
    ("android:windowBackground", "BACKGROUND"), ("android:colorBackground", "BACKGROUND"),
    ("colorSurface", "BACKGROUND"), ("colorSurfaceVariant", "BACKGROUND"), ("colorSurfaceContainer", "BACKGROUND"),
    ("colorSurfaceContainerHigh", "BACKGROUND"), ("colorSurfaceContainerHighest", "BACKGROUND"),
    ("colorSurfaceContainerLow", "BACKGROUND"), ("colorSurfaceContainerLowest", "BACKGROUND"),
    ("colorSurfaceDim", "BACKGROUND"), ("colorSurfaceBright", "BACKGROUND"),
    ("colorOnSurface", "TEXT"), ("colorOnBackground", "TEXT"), ("colorOnSurfaceVariant", "TEXT_SECONDARY"),
    ("colorPrimary", "ACCENT"), ("colorSecondary", "ACCENT"), ("colorTertiary", "ACCENT"), ("colorAccent", "ACCENT"),
    ("colorPrimaryInverse", "ACCENT"),
    ("colorOnPrimary", "ON_ACCENT"), ("colorOnSecondary", "ON_ACCENT"), ("colorOnTertiary", "ON_ACCENT"),
    ("colorOnError", "ON_ACCENT"),
    ("colorPrimaryContainer", "LIST_SELECTED"), ("colorSecondaryContainer", "LIST_SELECTED"),
    ("colorTertiaryContainer", "LIST_SELECTED"), ("colorErrorContainer", "LIST_SELECTED"),
    ("colorOnPrimaryContainer", "LIST_SELECTED_TEXT"), ("colorOnSecondaryContainer", "LIST_SELECTED_TEXT"),
    ("colorOnTertiaryContainer", "LIST_SELECTED_TEXT"),
    ("colorError", "ERROR"), ("colorOnErrorContainer", "ERROR"),
    ("colorOutline", "OUTLINE"), ("colorOutlineVariant", "OUTLINE_VARIANT"),
    ("colorSurfaceInverse", "SNACK_GROUND"), ("colorOnSurfaceInverse", "SNACK_TEXT"),
    ("colorControlNormal", "ICON"), ("colorControlActivated", "ICON_ACTIVE"), ("colorControlHighlight", "LIST_PRESSED"),
    ("android:textColor", "TEXT"), ("android:textColorTertiary", "TEXT_HINT"), ("android:textColorHint", "TEXT_HINT"),
    ("android:textColorHighlight", "TEXT_SELECTION"), ("android:textColorLink", "LINK"),
    ("android:editTextColor", "FIELD_TEXT"), ("editTextColor", "FIELD_TEXT"),
    ("android:statusBarColor", "STATUS_BAR"), ("android:navigationBarColor", "NAVIGATION_BAR"),
    ("preferenceCategoryTitleTextColor", "HEADING"),
    ("appBarColor", "TOOLBAR_GROUND"), ("toolbarBackgroundColor", "TOOLBAR_GROUND"), ("topBarColor", "TOOLBAR_GROUND"),
    ("actionBarTextColor", "TOOLBAR_TITLE"), ("overflowAndPopupMenuIconColor", "TOOLBAR_ICON"),
    ("popupBackgroundColor", "MENU_GROUND"), ("dialogBackground", "DIALOG_GROUND"),
    ("cardBackgroundColor", "CARD_GROUND"), ("selectedRowBackgroundColor", "LIST_SELECTED"),
    ("navDrawerItemColor", "DRAWER_TEXT"),
    ("bottomNavActiveIconColor", "BOTTOM_NAV_ACTIVE"), ("bottomNavIndicatorColor", "LIST_SELECTED"),
    ("dynDeckColor", "DECK_DYNAMIC"), ("newCountColor", "COUNT_NEW"), ("learnCountColor", "COUNT_LEARN"),
    ("reviewCountColor", "COUNT_REVIEW"), ("zeroCountColor", "COUNT_ZERO"), ("buryCountColor", "COUNT_BURIED"),
    ("showAnswerButtonBackground", "ANSWER_GROUND"), ("showAnswerColor", "ANSWER_GROUND"),
    ("answerButtonBackground", "ANSWER_GROUND"), ("showAnswerTextColor", "SHOW_ANSWER_TEXT"),
    ("againButtonTextColor", "EASE_AGAIN"), ("hardButtonTextColor", "EASE_HARD"),
    ("goodButtonTextColor", "EASE_GOOD"), ("easyButtonTextColor", "EASE_EASY"),
    ("againTextColor", "EASE_AGAIN"), ("hardTextColor", "EASE_HARD"), ("goodTextColor", "EASE_GOOD"),
    ("easyTextColor", "EASE_EASY"),
    ("againIconColor", "EASE_AGAIN"), ("hardIconColor", "EASE_HARD"), ("goodIconColor", "EASE_GOOD"),
    ("easyIconColor", "EASE_EASY"),
    ("againBackgroundColor", "EASE_GROUND"), ("hardBackgroundColor", "EASE_GROUND"),
    ("goodBackgroundColor", "EASE_GROUND"), ("easyBackgroundColor", "EASE_GROUND"),
    ("againButtonBackground", "EASE_GROUND"), ("hardButtonBackground", "EASE_GROUND"),
    ("goodButtonBackground", "EASE_GROUND"), ("easyButtonBackground", "EASE_GROUND"),
    ("maxTimerColor", "TIMER_MAX"), ("cardBrowserDivider", "BROWSER_DIVIDER"),
    ("suspendedColor", "ROW_SUSPENDED"), ("buriedColor", "ROW_BURIED"), ("markedColor", "ROW_MARKED"),
    ("duplicateColor", "ROW_DUPLICATE"),
    ("fabNormalColor", "FAB_GROUND"), ("fabPressedColor", "FAB_GROUND"),
    ("incrementerButtonBackground", "BACKGROUND"), ("incrementerButtonIconColor", "ICON"),
    ("buttonForegroundColor", "PILL_TEXT"), ("buttonRippleColor", "LIST_PRESSED"), ("buttonShadowColor", "BACKGROUND"),
    ("clozeColor", "LINK"), ("widgetStrokeColor", "OUTLINE"),
    ("badgeWarningColor", "BADGE_WARNING"), ("badgeErrorColor", "BADGE_ERROR"), ("badgeTextColor", "BADGE_TEXT"),
    ("reminderTroubleshootingOk", "ICON_CONNECT"), ("reminderTroubleshootingWarning", "BADGE_WARNING"),
    ("introductionLogoTransparent", "BACKGROUND"),
]

by_name = {r[0]: r for r in ROLES}


def rgba(h):
    v = int(h[1:], 16)
    return [(v >> 24) & 255, (v >> 16) & 255, (v >> 8) & 255, v & 255]


def value(name):
    d = by_name[name][4]
    if isinstance(d, str):
        return rgba(d)
    if d[0] == "=":
        c = value(d[1])
        return [int(c[0] * d[2]), c[1], c[2], c[3]] if len(d) == 3 else c
    a, b = value("BACKGROUND"), value("ACCENT")
    return [255] + [round(a[i] + (b[i] - a[i]) * d[1]) for i in (1, 2, 3)]


def hexs(c):
    return "#%02X%02X%02X%02X" % tuple(c)


def kdefault(d):
    if isinstance(d, str):
        return "0x%s.toInt()" % d[1:]
    if d[0] == "=":
        return "of(SkRole.%s)" % d[1] if len(d) == 2 else "alpha(of(SkRole.%s), %sf)" % (d[1], d[2])
    return "mix(%sf)" % d[1]


J = "AnkiDroid/src/main/java/com/ichi2/anki/shiroikuma/chrome/SkRoleTable.kt"
V = "AnkiDroid/src/main/res/values/"
HEAD = "GENERATED by tools/shiroikuma/gen_roles.py — edit the table there, never this file."

kt = ["// SPDX-License-Identifier: GPL-3.0-or-later", "", "// " + HEAD, "", "package com.ichi2.anki.shiroikuma.chrome", "",
      "import androidx.annotation.ColorRes", "import androidx.annotation.StringRes", "import com.ichi2.anki.R", "",
      "/** What kind of thing a section is: the colour of its heading icon and of its chip */",
      "enum class SkSectionKind { " + ", ".join(KINDS) + " }", "",
      "/** A top-level section of the 白い熊 暗記 UI page, in its default order */",
      "enum class SkSection(", "    val key: String,", "    @StringRes val labelRes: Int,", "    val icon: SkIcons.Icon,",
      "    val kind: SkSectionKind,", ") {"]
kt += ["    %s(\"%s\", R.string.sk_section_%s, SkIcons.Icon.%s, SkSectionKind.%s)," % (k.upper(), k, k, i, kind) for k, _, _, i, kind in SECTIONS]
kt += ["}", "", "/**", " * One settable colour. [key] is its preference key (absent = the default); [colorRes] is the",
       " * colour resource the theme overlay names for it, fed at run time by SkPalette.", " */",
       "enum class SkRole(", "    val key: String,", "    val section: SkSection,", "    @StringRes val labelRes: Int,",
       "    @ColorRes val colorRes: Int,", ") {"]
for n, key, sec, _, _ in ROLES:
    low = n.lower()
    kt.append("    %s(\"%s\", SkSection.%s, R.string.sk_role_label_%s, R.color.sk_role_%s)," % (n, key, sec.upper(), low, low))
kt += ["}", "", "/** The default of [role]: the two primaries are written here once, everything else derives */",
       "internal fun skRoleDefault(", "    role: SkRole,", "    of: (SkRole) -> Int,", "    alpha: (Int, Float) -> Int,",
       "    mix: (Float) -> Int,", "): Int =", "    when (role) {"]
kt += ["        SkRole.%s -> %s" % (n, kdefault(d)) for n, _, _, _, d in ROLES]
kt += ["    }", ""]
open(J, "w", encoding="utf-8").write("\n".join(kt))

x = ['<?xml version="1.0" encoding="utf-8"?>', "<!-- Fork: the colour ROLES as resources. " + HEAD,
     "     Each name is fed at run time by SkPalette with the colour its role has (Android 11+).",
     "     The values here are each role's computed default, which an older system shows.",
     "     Default values/ only: a qualified copy would beat the run-time value. -->",
     '<resources xmlns:tools="http://schemas.android.com/tools" tools:ignore="UnusedResources,MissingTranslation">']
x += ['    <color name="sk_role_%s">%s</color>' % (n.lower(), hexs(value(n))) for n, *_ in ROLES]
# section labels are preference titles: upstream's PreferenceTitleLengthTest wants the limit named
x += ['    <string name="sk_section_%s" maxLength="41">%s</string>' % (k, l) for k, l, *_ in SECTIONS]
x += ['    <string name="sk_role_label_%s">%s</string>' % (n.lower(), l.replace("'", "\\'")) for n, _, _, l, _ in ROLES]
x += ["</resources>", ""]
open(V + "sk_roles.xml", "w", encoding="utf-8").write("\n".join(x))

# the Japanese labels: every section and every role, or no build
missing = [n for n, *_ in ROLES if n not in JA]
assert not missing, "roles without a Japanese label: %s" % missing
assert set(JA) == {n for n, *_ in ROLES}, set(JA) - {n for n, *_ in ROLES}
j = ['<?xml version="1.0" encoding="utf-8"?>', "<!-- Fork: the Japanese labels of the colour roles. " + HEAD + " -->",
     '<resources xmlns:tools="http://schemas.android.com/tools" tools:ignore="UnusedResources">']
j += ['    <string name="sk_section_%s" maxLength="41">%s</string>' % (k, ja) for k, _, ja, *_ in SECTIONS]
j += ['    <string name="sk_role_label_%s">%s</string>' % (n.lower(), JA[n]) for n, *_ in ROLES]
j += ["</resources>", ""]
os.makedirs("AnkiDroid/src/main/res/values-ja", exist_ok=True)
open("AnkiDroid/src/main/res/values-ja/sk_roles.xml", "w", encoding="utf-8").write("\n".join(j))

# no slabs: in the default order no two neighbouring sections are of one kind; a flash at most once
for (a, *_, ka), (b, *_, kb) in zip(SECTIONS, SECTIONS[1:]):
    assert ka != kb, "neighbouring sections %s and %s share the kind %s" % (a, b, ka)
assert sum(1 for *_, k in SECTIONS if k == "FLASH") <= 1
assert SECTIONS[0][0] == "language"

t = ['<?xml version="1.0" encoding="utf-8"?>', "<!-- Fork: the 白い熊 theme overlay, applied to every theme in code (SkTheme.install).",
     "     " + HEAD, "     It holds no colour value: every colour attribute upstream's layouts and Material's widgets",
     "     read is pointed at a role colour resource (sk_roles.xml). -->",
     '<resources xmlns:tools="http://schemas.android.com/tools">',
     '    <style name="ThemeOverlay.Shiroikuma" parent="">']
t += ['        <item name="%s"%s>@color/sk_role_%s</item>' % (a, ' tools:ignore="NewApi"' if a == "android:navigationBarColor" else "", r.lower()) for a, r in ATTRS]
t += ['        <item name="android:textColorPrimary">@color/sk_text_primary</item>',
      '        <item name="android:textColorSecondary">@color/sk_text_secondary</item>',
      '        <item name="elevationOverlayEnabled">false</item>',
      "        <!-- upstream's own outline for widgets (made for its E-Ink theme): a regular pill's frame -->",
      '        <item name="widgetStrokeWidth">1.25dp</item>',
      "        <!-- the older study screen's answer buttons: an outlined pill -->",
      '        <item name="answerButtonRef">@drawable/sk_answer_button</item>',
      '        <item name="answerButtonRippleRef">@drawable/sk_answer_button</item>',
      '        <item name="viewInflaterClass">com.ichi2.anki.shiroikuma.ShiroikumaViewInflater</item>',
      "    </style>", "</resources>", ""]
open(V + "sk_theme.xml", "w", encoding="utf-8").write("\n".join(t))
for a, r in ATTRS:
    assert r in by_name, r
print(len(ROLES), "roles,", len(ATTRS), "attributes")
