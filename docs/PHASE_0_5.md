# Phase 0〜5 の検証記録

[再設計仕様と判定条件](LOCKCANVAS_REDESIGN.md) に対する開発版の記録。手元での確認と、実際の生活での効果を分ける。

## 使い始める

- 新規では「整える」から始まる。既存の作品がある場合と更新時は壁紙から始まる。設定で起動先を変更できる。
- 「音や振動を減らす」で一通目、連投、時間帯を選ぶ。設定変更は本人が Android 側で行う。広告と配送が同じ種類の場合は、配送まで静かになるため、送信元で分けられるか先に確認する。
- 「壁紙」では時計の大小と架空の通知量を切り替えて確認する。例は壁紙に描き込まれない。端末の時計や指紋センサーの位置との一致は保証しない。
- 「通知」の記録は初期状態で停止。許可、記録対象の選択、記録開始が必要。本文は送信元ごとに別途選ぶ。開始前の通知は Android の通知履歴を案内する。
- 消した通知も保存期限までは探せる。「あとで」は記録時から最大30日。元の通知が消えた場合、元の画面を開けないことがある。接続の連続性を確認できなければ未確認期間を表示し、本人が再開する。
- 手早く探したい場合にだけ、クイック設定で「通知を探す」を追加する。履歴用の常駐通知は出さない。

## ビルドと隔離

署名は [README](../README.md) を参照。device と debug は本人の許可後に選んだアプリが対象。uiTest は別 ID で模擬3アプリのみ。release は通知リスナー、履歴画面の外部入口、履歴タイルを登録しない。模擬送信モジュールは明示したビルドだけに含む。

```sh
./gradlew -PnotificationFixtures :fixture:assembleDebug :app:assembleUiTest :app:assembleUiTestAndroidTest
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleRelease :app:assembleDevice
```

個人の通知が一切ない検証用エミュレーターでのみ実施する。下の番号は検証した AVD の例。通常のスマートフォンには模擬アプリを入れず、通知アクセスも付与しない。

```sh
serial=emulator-5612
for apk in fixture/build/outputs/apk/*/debug/*.apk; do adb -s "$serial" install -r -g "$apk"; done
adb -s "$serial" install -r app/build/outputs/apk/uiTest/app-uiTest.apk
adb -s "$serial" install -r app/build/outputs/apk/androidTest/uiTest/app-uiTest-androidTest.apk
adb -s "$serial" shell cmd notification allow_listener com.lockcanvas.app.uitest/com.lockcanvas.app.notifications.CaptureService
adb -s "$serial" shell am instrument -w -e class com.lockcanvas.app.HistoryFlowTest com.lockcanvas.app.uitest.test/androidx.test.runner.AndroidJUnitRunner
adb -s "$serial" shell cmd notification disallow_listener com.lockcanvas.app.uitest/com.lockcanvas.app.notifications.CaptureService
```

## 模擬入力と測定範囲

`scripts/replay-notifications.sh emulator-5612 default` の末尾を次の各条件に変更する。反復すると同じ ID が更新されるため、初回の割り込みを比較する際は各条件の前に模擬通知を消す。

|条件|入力|API 35 で確認した掲載件数|
|---|---|---|
|default|通常の広告10、配達1、模擬着信1、模擬アラーム1|配送アプリ11、チャット2|
|quiet|広告だけ低い重要度|配送アプリ11、チャット2|
|shared|広告と配達が同じ低い重要度|配送アプリ11、チャット2|
|search|3アプリ各10件、配達607を送信側で取消|この範囲のIDで配送9、チャット10、ショップ10|

件数は Android の掲載状態。模擬着信・アラームはカテゴリ付き通知。実際の通話・目覚まし、Pixel の標準設定を変えた比較、音、振動、点灯、ポップアップの実測は別途必要。

## 残る検証

- 保存は Android 標準 SQLite のトランザクションを使用。Room と KSP の取得が安定しなかったため。現在は一覧を LazyColumn で描画し、期限内の全行を読み込んで絞り込む。DB からのページ単位の取得と大量履歴の性能検証は未完了。
- 記録用 DB はバックアップと端末移行から除外。復元実験、空き容量不足、再ロック、認証中止、プロセス終了中の権限変更、長時間の失効・復帰は実機での確認が残る。
- 写真の確定直後の強制終了、旧版データを含む更新、API 26 と36以降の一連の操作、小画面・大文字・TalkBack、屋外と夜間の視認性、3日間の使用感と電池差、再発見時間は未判定。

## 実行記録（2026-12-26）

- API 35 の専用 AVD で、新規起動 → 整える → 消した通知を探す → 記録の設定を確認。通知アクセスを許可しただけでは記録なし。模擬配送のみ本文ありで開始し、新着1件を送信側から取り消した後に、詳細で消去状態、保存期限と本文を確認。個別消去を確定し、記録を停止できた。
- debug 単体テスト119件が成功。SQLite のロールバック、期限、保留、再投稿、削除、権限再付与時の再開防止、起動先、ToDo の非表示、壁紙の下書きなどを含む。
- API 35 では6桁の模擬番号を含む通知が Android によって秘匿され、送信時のタイトルと本文を検索できなかった。OS が返さない内容は復元しない。通常の配達更新シナリオは3桁のサンプルで分離した。
- API 26〜29 は管理プロファイル判定の制限からシステムユーザーに限定。debug lint はエラー0件、target SDK 35 の警告1件。既存の quick サービスの specialUse 宣言と用途は統合マニフェストで確認。
- API 35 で HistoryFlowTest は「あとで」保存 → 更新 → 送信元から取消 → 更新前の語で検索 → 元と最新の内容を確認 → 消去キャンセル → 消去確定を通過。CanvasControlsTest は2件成功。壁紙は16種類のロック・ホーム両面、大小時計と通知量、長文と絵文字の編集・取り消し・下書き再開を確認した。
- debug、device、release の APK で専用証明書を照合。APK の Manifest で通知リスナーの登録は順に1、1、0件。端末版は API 35 で起動を確認した。個人端末の通知は取得していない。

## 0.3.1（13）Pixel 10 Pro での再検証

2026-12-26、Android 17 の 0.3.0（12）から同一専用署名で上書き更新。初回インストール日時が維持され、端末から読み戻した APK とビルドした device APK が一致した。

- 壁紙「オーロラガラス」で大時計・架空の通知4件を選択。全画面 → 拡大＋ → 全体 → 閉じるで同じ条件に復帰。壁紙は適用していない。表示は端末のロック画面を想定した例。
- 通知アクセスなしで記録の説明を開き、スクロール前に同意と「今はしない」の両方を確認。詳細を展開し、記録せずに戻れた。
- 「整える」→「音や振動を減らす」→「アプリ別の通知設定を開く」で Pixel の「アプリの通知」に到達。設定変更なしで戻り、確認用の「設定の続き」を取り消した。通知アクセス・通知送信権限はいずれもオフ。
- API 35 の隔離環境では模擬配送の掲載中に種類別の設定、取消後にアプリ別の設定へ遷移。単体119件、UI 7件が成功。debug lint はエラー0、target SDK 35 の警告1件。実際の通知音や振動への効果は未測定。
