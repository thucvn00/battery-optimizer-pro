# Battery Optimizer Pro (Android Kotlin / Material 3)

Ứng dụng mô phỏng tối ưu pin kết hợp Resource Monitor, phát đồng thời 2 video + 1 audio nền bằng Media3 ExoPlayer và lớp phủ hiệu ứng CRT/Glitch.

## 1. Tệp Media (`res/raw/`)

Ba tệp media mặc định đã được đặt trong `app/src/main/res/raw/`:
- `app/src/main/res/raw/video.mp4`
- `app/src/main/res/raw/video1.mp4`
- `app/src/main/res/raw/audio.mp3`

Ngoài ra, bạn có thể nhấn nút **Chọn file Media** trong app để chọn video/audio khác từ thiết bị.

## 2. Cấu hình Shizuku

1. Cài đặt ứng dụng **Shizuku** trên thiết bị Android.
2. Bật **Gỡ lỗi không dây (Wireless Debugging)** hoặc kết nối ADB qua máy tính:
   ```bash
   adb shell sh /sdcard/Android/data/moe.shizuku.privileged.api/start.sh
   ```
3. Mở app **Battery Optimizer Pro** → nhấn **Shizuku** → xác nhận cấp quyền trên hộp thoại của Shizuku.

## 3. Cấp quyền Accessibility & Overlay

- **Overlay (`SYSTEM_ALERT_WINDOW`)**: Nhấn nút **Overlay** trong app → bật *Cho phép hiển thị trên ứng dụng khác*.
- **Accessibility Service**: Nhấn nút **Trợ năng** → chọn **Battery Optimizer Pro Monitor** → bật công tắc và xác nhận.
- **Thông báo (Android 13+)**: Nhấn **Media/Thông báo** để cấp `POST_NOTIFICATIONS`.

## 4. Build APK Debug & Release

Mở thư mục dự án trong **Android Studio** (hoặc dùng Gradle Wrapper nếu có):

- **Debug APK**:
  - Android Studio: `Build > Build Bundle(s) / APK(s) > Build APK(s)`
  - CLI: `./gradlew assembleDebug` → output tại `app/build/outputs/apk/debug/app-debug.apk`
- **Release APK**:
  - Android Studio: `Build > Generate Signed Bundle / APK... > APK` (chọn keystore ký ứng dụng)
  - CLI (sau khi cấu hình `signingConfigs` trong `app/build.gradle.kts`): `./gradlew assembleRelease`
