# TuiVoz Android

Ứng dụng Android (Kotlin + Jetpack Compose) dùng API JSON của TuiVoz. Xem [docs.md](./docs.md) để biết kiến trúc chi tiết.

## Build bằng GitHub Actions

Cần thêm các secret trong **Settings → Secrets and variables → Actions**:

| Secret | Mô tả |
| --- | --- |
| `ANDROID_KEYSTORE_BASE64` | Keystore release (`.jks`) mã hoá base64 |
| `ANDROID_KEYSTORE_PASSWORD` | Mật khẩu keystore |
| `ANDROID_KEY_ALIAS` | Alias của key |
| `ANDROID_KEY_PASSWORD` | Mật khẩu key |
| `TELEGRAM_BOT_TOKEN` | (tuỳ chọn) bot gửi APK |
| `TELEGRAM_CHAT_ID` | (tuỳ chọn) chat nhận APK |

### 1. Build tự động khi push (`android-debug.yml`)

Push lên `main` (đổi file không phải `.md`) hoặc bấm **Run workflow** sẽ tự build APK release, upload artifact `tuivoz-release-apk` và gửi APK qua Telegram nếu có secret.

### 2. Build và tạo Release (`android-release.yml`)

Vào **Actions → Android Release APK → Run workflow**, nhập:

- `version_name` — phiên bản (vd `1.2.0`)
- `version_code` — số build (để trống sẽ tự tính từ `version_name`)

Workflow build APK, tạo GitHub Release tag `v<version_name>` kèm `Tuivoz.apk`.

> Cả hai workflow dùng JDK 17, Gradle 9.6.1 và Android SDK platform 37.1 (tự cài trên runner).
