# Galaxy Fit Now Bar (Round 635)

Áp dụng như Galaxy Watch cho 7 dòng đã phát hành: Galaxy Fit3,
Galaxy Fit2, Galaxy Fit, Galaxy Fit e, Gear Fit2 Pro, Gear Fit2,
Gear Fit. Fit4 chỉ nhận diện thận trọng qua tên/deviceCode
17220–17222; chưa ghi thông số/màu khi chưa có bằng chứng.

- Pill riêng, thứ tự Buds → Watch/Fit → Sạc; Watch và Fit
  cùng tầng, không ép Watch nằm trên Fit.
- %/sạc/ETA lấy từ widget Pin Samsung ẩn như Watch; widget
  thắng % Bluetooth stack cho Fit. Không có % thật thì không
  bịa ETA/bolt.
- ETA học theo từng model, prior theo pin rated: Fit3 13 ngày,
  Fit2 15 ngày (rated 15–21), Fit 7, Fit e 6, Gear Fit2 Pro/
  Gear Fit2/Gear Fit 3 ngày.
- Màu: Fit3 deviceCode 17192 Gray đã chứng minh; 17193/17194
  và Fit4 giữ trung tính. Dòng cũ chỉ tự nhận khi tên chứa màu
  rõ ràng; còn lại chọn tay 7 dòng trong picker.
- Gear Fit % chưa chứng minh nguồn; chỉ hiện khi widget/stack
  thật sự cấp.
- Log quyết định: `Battery widget BAND level=X charging=...`
  khớp % thật trên vòng.
