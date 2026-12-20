# ライブ壁紙を使いながら編集テストを行う

Android は instrumentation 開始時に対象のプロセスを停止する。
壁紙を設定した通常版を対象にすると、同じプロセスの壁紙エンジンも停止する。
Android 15 の検証環境では再接続が10秒を超えると標準壁紙に戻った。

## 再現確認の手順

1. 専用のエミュレーターを用意する。画面ロックはスワイプ解除を使う。
2. 以下で通常版とテスト用の2つの APK をビルドし、ビルド終了を待つ。
3. 通常版をインストールし、ホームとロックの両方に LockCanvas を設定する。
4. シリアルを指定して確認スクリプトを実行する。例の番号は対象に合わせて変更する。

```sh
./gradlew :app:assembleDebug :app:assembleUiTest :app:assembleUiTestAndroidTest
adb -s emulator-5574 install -r app/build/outputs/apk/debug/app-debug.apk
# 通常版でライブ壁紙を設定した後に実行
scripts/check-wallpaper.sh emulator-5574
```

編集テストの対象は com.lockcanvas.app.uitest。旧版の com.lockcanvas.app.test は使用しない。
テスト用アプリでは壁紙を設定せず、編集途中のデータを残さない。
スクリプトは起動完了と CPU の空きを確認し、テスト用の DEX を事前検証する。
通常版の起動、編集テスト、消灯、点灯、解除を3回繰り返す。
通常版の PID と壁紙接続の識別子が維持され、各回のテストが通ることを確認する。
端末の空き CPU が不足した場合はテストを開始せず終了する。実行中の失敗は自動再試行しない。
表示の重なりや描画の確認には別途ホームとロックの画面を確認する。

各回は長文・絵文字の追加と編集、取り消し、画面別の設定、破棄までを実行する。
ロック中と解除後に OS の状態も確認する。CAPTURE_DIR に既存の出力先の絶対パスを指定すると各回のロック・ホーム画面を保存できる。

16種類のテンプレートの画像取得は連続テストの後に独立して実行できる。
専用エミュレーターで通知などが出ていないことを確認する。画面全体が撮影対象となる。

```sh
adb -s emulator-5574 shell am instrument -w -e class com.lockcanvas.app.WallpaperPreviewTest#everyPresetOpensOnBothSurfaces com.lockcanvas.app.uitest.test/androidx.test.runner.AndroidJUnitRunner
```
