# EdgeFlow (`com.hieu.edgegesture`)

Ứng dụng cử chỉ cạnh màn hình dành cho Android / ColorOS (OPPO Find X9 Ultra), lấy cảm hứng từ hiệu ứng vuốt hiện đại của **One Hand Operation+** nhưng **không sử dụng Dịch vụ Trợ năng (`AccessibilityService`)** để tránh bị các ứng dụng ngân hàng chặn.

## Tính năng chính
- **Không dùng Trợ năng (`AccessibilityService`)**: Hoàn toàn an toàn với các ứng dụng ngân hàng.
- **Dùng song song với vuốt Back mặc định của ColorOS**: Chỉ loại trừ cử chỉ hệ thống (`systemGestureExclusionRects`, giới hạn an toàn dưới `200dp/cạnh`) đúng vùng Handle; toàn bộ phần cạnh còn lại giữ nguyên thao tác Back gốc của máy.
- **Chỉ hiện 2 vạch căn chỉnh trong app**: Vạch mờ hai bên cạnh chỉ hiển thị khi đang mở màn hình cài đặt EdgeFlow để căn vị trí; khi thoát ra ngoài, vùng chạm tàng hình hoàn toàn.
- **Hiệu ứng giọt nước & mũi tên đồng bộ ColorOS**: Đường cong cubic Bézier liền mép màn hình, xoay góc mượt theo hướng vuốt (`-40°`, `0°`, `+40°`), tuỳ chọn bật/tắt nhãn tên tác vụ.
- **6 hướng độc lập cho từng cạnh Trái / Phải**: Vuốt ngang, Chéo lên, Chéo xuống × Ngắn / Dài (điều chỉnh được vị trí dọc, chiều cao, độ rộng từ `6dp`, góc chéo và rung phản hồi).
- **Thanh âm lượng ColorOS tầm ngón cái**: Mô phỏng phong cách viên thuốc kính mờ trung tính đặt sát mép ở nửa dưới màn hình theo cạnh vừa vuốt, tự hiệu chỉnh bước âm lượng theo hệ thống, tự ẩn sau khoảng thời gian rảnh tuỳ chọn (`1.5s – 6.0s`) tính từ lần tác động cuối.
- **Quick Tools & App Switcher nổi**: Đèn pin, Xoay màn hình, Thông báo, Bảng mạng, Điều khiển nhạc, Độ sáng, Âm lượng, Chuyển nhanh app gần đây (`UsageStatsManager`), Tự ẩn theo app chỉ định, Quick Settings Tile, và hỗ trợ tuỳ chọn **Shizuku** (tắt mặc định) cho Back/Đa nhiệm/Khóa máy/Chụp màn hình.

## Build từ mã nguồn
Yêu cầu JDK 17+ và Android SDK (`compileSdk 36`, `minSdk 33`):

```bash
./gradlew assembleRelease
```

File APK đầu ra: `app/build/outputs/apk/release/app-release.apk`.

## Tự động build APK bằng GitHub Actions
Workflow [`.github/workflows/build-apk.yml`](.github/workflows/build-apk.yml) tự động build APK trên cloud:
- **Push / Pull Request vào `main`**: Tự build `app-release.apk` và tải về tại tab **Actions → chọn lần chạy → Artifacts** (`edgeflow-release-apk`).
- **Chạy thủ công (`Run workflow`)**: Chọn build `release`, `debug` hoặc `both`.
- **Phát hành Release tự động**: Khi push tag có tiền tố `v` (ví dụ `git tag v1.0.1 && git push origin v1.0.1`), workflow tự tạo GitHub Release và đính kèm file `EdgeFlow-v1.0.1.apk`.

### Tuỳ chọn ký APK bằng Release Keystore (GitHub Secrets)
Nếu không cấu hình Secrets, bản `release` sẽ tự fallback sang `debug` keystore như khi build máy cá nhân. Để ký cố định (cài đè cập nhật không lỗi chữ ký), thêm 4 secret tại **Settings → Secrets and variables → Actions**:
- `KEYSTORE_BASE64`: Nội dung file `.jks` / `.keystore` đã mã hoá base64 (`base64 -w 0 release.keystore` trên Linux hoặc `base64 -i release.keystore | tr -d '\n'` trên macOS).
- `KEYSTORE_PASSWORD`: Mật khẩu keystore.
- `KEY_ALIAS`: Tên alias của key.
- `KEY_PASSWORD`: Mật khẩu key.

Khi build local có keystore riêng, có thể truyền cùng các biến môi trường `KEYSTORE_PATH`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`.

