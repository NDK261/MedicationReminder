# Nhắc Uống Thuốc (MedRemind)

Ứng dụng Android bằng Java và XML, thiết kế cho người lớn tuổi. Giao diện tiếng Việt có chữ lớn, nút dễ bấm và bốn mục điều hướng. Dữ liệu lưu bằng SQLite trên thiết bị.

## Mở trong Android Studio

1. Chọn **File → Open** và mở thư mục `MedicationReminder` chứa `settings.gradle`.
2. Chờ **Gradle Sync**. Cài **Android SDK Platform 36.1** và **Build-Tools 36.0.0** qua SDK Manager nếu Android Studio yêu cầu. Trong phần **Gradle JDK**, chọn JDK đi kèm Android Studio.
3. Chọn máy ảo hoặc điện thoại chạy Android 8.0 (API 26) trở lên, chọn cấu hình **app**, rồi nhấn **Run ▶**.

Nếu build bằng PowerShell, đặt `JAVA_HOME` tới JDK đang dùng và chạy `.\gradlew.bat assembleDebug` trong thư mục dự án. Gradle 9.5 và Android Gradle Plugin 9.3.1 có trong cấu hình. Lần đầu đồng bộ cần tải các thành phần còn thiếu. APK debug xuất ra ở `app/build/outputs/apk/debug/app-debug.apk`.

Nếu đang làm việc ngoại tuyến và Gradle báo thiếu gói AAPT2 cho Windows, có thể dùng AAPT2 trong Android SDK đã cài để tạo APK:

```powershell
$aapt = Join-Path $env:LOCALAPPDATA 'Android\Sdk\build-tools\36.0.0\aapt2.exe'
.\gradlew.bat --offline "-Pandroid.aapt2FromMavenOverride=$aapt" assembleDebug
```

## Chạy thử

1. Mở ứng dụng, bấm **Bắt đầu sử dụng → Thêm thuốc mới**. Nhập tên kiểm thử, rồi bấm **Lưu thuốc**.
2. Tại **Đặt giờ nhắc**, chỉnh giờ cách hiện tại 2–3 phút bằng nút cộng/trừ hoặc chạm vào số giờ. Bấm **Thêm giờ uống**, chọn ngày hôm nay trong tuần và bấm **Lưu lịch nhắc**. Bạn có thể thêm nhiều giờ vào cùng lịch.
3. Cho phép gửi thông báo khi Android hỏi. Nếu cần bật lại, vào **Cài đặt → Kiểm tra / Đổi quyền thông báo**. Trên Android 12 trở lên, vào **Đổi quyền nhắc đúng giờ** để cấp quyền báo thức chính xác. Trước khi cấp quyền này, giờ thông báo có thể bị Android trì hoãn.
4. Về màn hình chính của điện thoại và chờ thông báo. Chạm thông báo để chọn **Đã uống thuốc**, **Bỏ qua** hoặc **Chưa uống**. Xem và lọc kết quả trong **Lịch sử**.
5. Trong **Tủ thuốc**, thử đặt lại giờ, sửa thuốc hoặc tạm ngừng. Trong **Cài đặt**, thử chọn âm chuông khác và bấm **Nghe thử chuông**.

Lịch nhắc được đăng ký lại sau khi khởi động điện thoại, thay đổi giờ hay múi giờ hệ thống. Nếu dùng chức năng **Buộc dừng** của Android, hãy mở lại ứng dụng để đăng ký lại lịch.

## Mã nguồn

- `MainActivity`, `FormScreens`, `Ui` và `res/layout` dựng bảy màn hình theo mẫu Google Sites.
- `Store` quản lý ba bảng thuốc, lịch nhắc và lịch sử. `Plans` tính ngày áp dụng và lần nhắc tiếp theo.
- `Reminders`, `ReminderReceiver` và `RescheduleReceiver` đăng ký lịch và phát thông báo Android.
