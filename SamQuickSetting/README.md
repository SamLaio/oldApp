# SamQuickSetting

`SamQuickSetting` 是由舊版 `Quicker` 概念重建的原生 Android Kotlin 懸浮快速設定面板 app。

## 現況

- app 名稱：`SamQuickSetting`
- package / applicationId：`tw.idv.samliao.quick.setting`
- 版本：`0.11`
- `versionCode`：`11`
- 最低版本：Android 10，`minSdk 29`
- `targetSdk` / `compileSdk`：`35`
- 技術：原生 Android Kotlin，無第三方 UI 框架。

## 已實作功能

- 桌面圖示啟動後直接開啟懸浮面板。
- 設定頁可：
  - 開啟懸浮面板
  - 側邊條設定：顯示 / 隱藏、寬度與長度
  - 加入設定鈕
  - 加入應用程式
  - 選擇面板背景
  - 選擇格數
  - 鎖定 / 解鎖面板
  - 開啟 / 關閉 debug log，預設關閉
  - 清空面板內容
- 側邊條可拖曳，放手後吸附螢幕左右邊，點擊才開啟懸浮面板。
- 側邊條依直向、橫向分別記住位置。啟用後由前景服務維持，點通知可進入側邊條設定。選擇「隱藏側邊條」會停止服務。
- 若側邊條意外脫離，服務會嘗試重新掛回。服務若已停止，從桌面開啟 App 或進入設定頁時會依啟用狀態與懸浮權限恢復側邊條。
- 面板資料已改為 `active_panel` / `panel_count` 架構；目前預設只有第一個面板。
- 格數與鎖定狀態為所有面板共用設定，項目、背景與位置則跟著各面板獨立保存。
- 懸浮面板使用 `TYPE_APPLICATION_OVERLAY`。
- 面板格數：
  - `3 x 4`
  - `4 x 5`
  - `5 x 6`
- 面板背景：
  - 黑色點紋
  - 灰色點紋
  - 藍色點紋
  - 紫色點紋
  - 藍色泡泡
  - 綠色泡泡
- 面板項目可拖曳排列。
- 按鈕以列、欄記住在格線中的相對位置。面板開啟時旋轉螢幕，會依新尺寸重新繪製，保留原有格位。亮度和音量各占一整列。
- 「設定面板」和「關閉面板」獨立於格線之外，直向在下方，橫向在右側。橫向依完整內容高度排列，可上下捲動。
- 舊版像素座標首次使用時會換算為格位。舊資料沒有記錄方向，轉換以直向排列為準。
- 長按面板項目後可拖到刪除球移除。
- 亮度與音量使用跨整列滑桿。
- 「應用程式」以 package 開啟 App。

## 可加入的工具

系統設定：

```text
亮度
音量
鈴聲/震動模式
螢幕逾時
自動旋轉
自動同步
Wi-Fi 設定
Bluetooth 設定
位置設定
Wi-Fi 熱點設定
NFC 設定
```

指示器：

```text
儲存空間資訊
電量
```

工具：

```text
手電筒
應用程式
```

## 權限與限制

- 需要「顯示在其他應用程式上層」才能顯示懸浮面板或側邊條。
- 側邊條使用 `FOREGROUND_SERVICE` 和 `FOREGROUND_SERVICE_SPECIAL_USE`。Android 13 以上可允許通知以顯示側邊條的常駐通知，拒絕通知仍可使用側邊條。
- Android 可在受保護的畫面隱藏懸浮視窗。前景服務無法覆蓋這類畫面，也無法防止使用者強制停止 App。
- 亮度、螢幕逾時、自動旋轉需要「允許修改系統設定」。
- 鈴聲／震動模式首次使用可能要求「勿擾模式存取權」。
- 手電筒需要相機權限。
- Wi-Fi、Bluetooth、位置、熱點、NFC 等在現代 Android 上多數不能直接靜默切換，因此目前多數是開啟對應系統設定頁或顯示狀態。
- 不移植舊版直接切行動資料、飛航模式、4G/WiMAX、清全 app cache、讀系統 log、把第三方桌面 widget 放進面板等功能。

## 重要檔案

```text
app/src/main/kotlin/tw/idv/samliao/quick/setting/MainActivity.kt
app/src/main/kotlin/tw/idv/samliao/quick/setting/FloatingPanelService.kt
app/src/main/kotlin/tw/idv/samliao/quick/setting/PanelHandleService.kt
app/src/main/kotlin/tw/idv/samliao/quick/setting/PanelLauncherActivity.kt
app/src/main/kotlin/tw/idv/samliao/quick/setting/PanelConfig.kt
app/src/main/kotlin/tw/idv/samliao/quick/setting/QuickActions.kt
app/src/main/AndroidManifest.xml
```

## 建置

```powershell
cd D:\github\oldApp\SamQuickSetting
.\gradlew.bat :app:assembleDebug
```

Release：

```powershell
. D:\project\apkKey\oldApp.local.ps1
cd D:\github\oldApp\SamQuickSetting
.\gradlew.bat :app:assembleRelease
```

## Release 輸出

```text
SamQuickSetting/release/[版本]/release.apk
SamQuickSetting/release/[版本]/release-notes.md
```
