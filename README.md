# LockCanvas

Android のロック画面で通知の音、消した通知の探し方、壁紙の見やすさを整えるアプリです。[再設計仕様](docs/LOCKCANVAS_REDESIGN.md)

## Android 専用署名

0.3.0（12）から debug、device、release は同一の専用証明書を使用します。
1Password の「LockCanvas / Android署名 / 現役」から `.local/LockCanvas.keystore` と
`.local/signing.properties`（storePassword、keyAlias、keyPassword）を復元してください。
証明書の SHA-256 が `4ad067400e9af7292deaba21da9a25c2d22f8883556c13a507ef9d21ab033333` と一致しない場合はビルドを停止します。
旧 Android Debug 署名からの移行は上書きできず、アンインストールすると作品や設定が消えます。

`:app:assembleDevice` は通知履歴を試す端末用です。通常の release は受信サービスを含みません。
