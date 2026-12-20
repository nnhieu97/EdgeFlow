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
