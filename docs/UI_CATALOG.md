# LockCanvas UIカタログ

2026-12-20 更新。形状は [Theme.kt](../app/src/main/java/com/lockcanvas/app/ui/theme/Theme.kt)、配色は [Color.kt](../app/src/main/java/com/lockcanvas/app/ui/theme/Color.kt) を参照。各部品の状態と操作は下記の実装を正本とする。

| 部品と実装 | 使用場面 | 表示の判断 |
|---|---|---|
| [DesignThumbnailCard](../app/src/main/java/com/lockcanvas/app/ui/screens/HomeScreen.kt) | 使用中・マイデザイン・テンプレート | 作品を先に見せる。使用中だけ枠を付け、設定・再開の状態は作品の下に記す。動きの説明はメニューと幅を取り合わない独立した行に置く。 |
| [HomeScreen](../app/src/main/java/com/lockcanvas/app/ui/screens/HomeScreen.kt) | 一覧・仕上がり | 新規作成は一覧先頭の補助色ボタン。仕上がりでは設定先の注意と主操作を隣接させる。復元は対象がある時だけ。 |
| [WallpaperLayout](../app/src/main/java/com/lockcanvas/app/ui/screens/WallpaperLayout.kt) | 仕上がり・編集 | 縦長なら作品の下、横長なら隣に操作を配置。操作領域はスクロールできる。 |
| [SurfacePicker / PlacementPicker](../app/src/main/java/com/lockcanvas/app/ui/screens/LockScreenExample.kt) | ロック・ホーム・元の配置と、画面ごとの配置選択 | 共通の WallpaperChoices で横幅を均等に分け、選択は面・枠・読み上げ状態で示す。元の配置では調整列を出さない。 |
| [InteractiveCanvasStage / DockTabItem](../app/src/main/java/com/lockcanvas/app/ui/screens/EditorScreen.kt) | 直接編集・仕上がり | 大きな作品と状況別ヒント。写真・背景・文字・パーツ・その他のドックは編集時のみ。ツールは選択時に開き「完了」で閉じる。 |
| [LabeledSlider / FreeColorRow](../app/src/main/java/com/lockcanvas/app/ui/screens/EditorFxPanels.kt) | 文字・背景・動きの調整 | 数値と効果の調整を同じスライダーに統一。色見本はチェックと読み上げ名を付け、自由色は詳細ダイアログへ。 |
| [SpecListItem / FeatureSwitch](../app/src/main/java/com/lockcanvas/app/ui/screens/SettingsInfoScreen.kt) | 設定・権限・注意事項 | 説明は控えめなアイコンと本文。スイッチはラベルと操作を一つにまとめる。取り消せない初期化には確認を残す。 |
| [QuickActionSection](../app/src/main/java/com/lockcanvas/app/ui/screens/QuickActionSection.kt) | 通知・アプリ選択 | 即時変更はスイッチ、次の画面や選択肢を開く行には矢印。 |
| [TodoScreen](../app/src/main/java/com/lockcanvas/app/ui/screens/TodoScreen.kt) | タスクの追加と整理 | 入力中もラベルを残す。空欄では追加ボタンを無効にする。 |
