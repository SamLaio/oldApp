# SamQuickSetting

`SamQuickSetting` 是由舊版 `Quicker` 概念重建的原生 Android Kotlin 懸浮快速設定面板 app。

## 現況

- app 名稱：`SamQuickSetting`
- package / applicationId：`tw.idv.samliao.quick.setting`
- 版本：`0.13.1`
- `versionCode`：`14`
- 最低版本：Android 10，`minSdk 29`
- `targetSdk` / `compileSdk`：`35`
- 技術：原生 Android Kotlin，無第三方 UI 框架。

## 使用與編輯面板

開啟面板時預設為一般模式。向左滑到下一面，向右滑回上一面。拖動時整頁內容跟著手指移動，可以先看到相鄰面板。慢慢拖過半頁再放手就會翻頁，未過半會滑回原位。快速甩動可直接切換一面。

![向左拖曳面板預覽相機頁，放手後滑回原頁](docs/images/panel-swipe.jpg)

圖中由左至右，先是原本的面板，接著向左拖出相機頁。因為還沒拖過半頁，放手後面板滑回原位。底部按鈕和圓點全程固定。

也可以直接點選圓點切換。直向時圓點位於底部按鈕上方，橫向時位於格線下方。實心圓代表目前面板，空心圓代表其他面板，例如「○ ○ ● ○ ○」表示正在看五面中的第三面。只有一面時隱藏圓點，超過七面時會跟著目前位置顯示相鄰的七面。再次開啟時會回到上次使用的面板。

一般模式可以操作按鈕及調整滑桿，無法移動或刪除按鈕。從亮度或音量滑桿起手會調整數值，切換面板請從滑桿以外的位置起手。

點「編輯面板」後，按鈕及滑桿暫停原有功能。從空格左右滑動或點上方箭頭切換面板，中央的「面板 n / m ▼」可管理這一面。

| 位置 | 操作 |
|---|---|
| 空格的 ＋ | 在指定格加入系統設定、指示器、應用程式或工具。應用程式清單會在名稱前顯示 App 圖示。亮度、音量各占整列。 |
| 已有的按鈕或滑桿 | 直接拖曳移位。要移除單一項目，拖到操作列中央的橘色垃圾桶，等圓球變紅再放手，最後按「完成」儲存。 |
| 面板標題 | 隱藏、還原、清空顯示中的項目、更換這一面的背景，或調整共用格數。 |
| 操作列的 ＋ | 新增空白面板，切換到新面板並繼續編輯。 |
| 操作列的 － | 確認後移除目前面板，至少保留一面。 |
| 取消 | 放棄本次所有面板的變更，回到進入編輯前的面板。 |
| 完成 | 一次儲存所有面板，回到一般模式。 |

編輯時可以轉向螢幕。草稿只留在記憶體，程序終止會失去未儲存的變更。隱藏項目不占格，清空可見項目時仍保留。還原時若已滿格，需先騰出空間。調小共用格數時，所有面板都必須放得下。

## 已實作功能

- 桌面圖示啟動後直接開啟懸浮面板。
- 設定頁可：
  - 開啟懸浮面板
  - 側邊條設定：顯示 / 隱藏、寬度與長度
  - 設定手電筒自動關閉時間、管理相機權限
  - 開啟 / 關閉 debug log，預設關閉
- 側邊條可拖曳，放手後吸附螢幕左右邊，點擊才開啟懸浮面板。
- 側邊條依直向、橫向分別記住位置。啟用後由前景服務維持，點通知可進入側邊條設定。選擇「隱藏側邊條」會停止服務。
- 若側邊條意外脫離，服務會嘗試重新掛回。服務若已停止，從桌面開啟 App 或進入設定頁時會依啟用狀態與懸浮權限恢復側邊條。
- 預設只有第一面。所有面板共用格數與側邊條設定，每面各自保存項目、隱藏狀態、背景與位置。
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
- 按鈕以列、欄記住在格線中的相對位置。面板開啟時旋轉螢幕，會依新尺寸重新繪製，保留原有格位。亮度和音量各占一整列。
- 操作列獨立於格線之外，直向在下方，橫向在右側。內容可上下捲動，編輯時可從格線左右兩側的留白處起手。
- 舊版像素座標首次使用時會換算為格位。舊資料沒有記錄方向，轉換以直向排列為準。
- 編輯時拖曳靠近上下邊緣會自動捲動。
- 亮度與媒體音量使用跨整列滑桿。點亮度圖示切換自動或手動，手動時放開滑桿才套用。媒體滑桿依手機實際音量檔位顯示百分比。
- 「分項音量」分別顯示媒體、鈴聲、通知、鬧鐘、通話、系統音量。按確定只寫入有變更的項目。部分裝置會連動鈴聲和通知。
- 點鈴聲按鈕選擇震動、鈴聲或靜音。鈴聲加震動會開啟系統聲音設定。無震動馬達時選擇震動會提示不支援並保留原模式。點螢幕逾時可直接選 15 秒、30 秒、1、2、5 或 10 分鐘。
- 點電量查看電源、溫度及其他電池資訊，並可開啟系統耗電頁。側邊條通知另有「開啟面板」操作。
- 手電筒預設 15 分鐘後自動關閉，可改成 5、10、30 分鐘或不自動關閉。倒數只管理由本 App 開啟的燈，系統休眠可能延後執行。
- 「螢幕燈」用白色全螢幕照明，可選點擊、延遲三秒、直立亮平放暗或搖動切換。離開時停止感測並解除視窗亮度覆寫。
- 「應用程式」以 package 開啟 App。

## 可加入的工具

系統設定：

```text
亮度
音量
分項音量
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
螢幕燈
```

## 權限與限制

- 需要「顯示在其他應用程式上層」才能顯示懸浮面板或側邊條。
- 側邊條使用 `FOREGROUND_SERVICE` 和 `FOREGROUND_SERVICE_SPECIAL_USE`。Android 13 以上可允許通知以顯示側邊條的常駐通知，拒絕通知仍可使用側邊條。
- Android 可在受保護的畫面隱藏懸浮視窗。前景服務無法覆蓋這類畫面，也無法防止使用者強制停止 App。
- 亮度、螢幕逾時、自動旋轉需要「允許修改系統設定」。
- 鈴聲／震動模式首次使用可能要求「勿擾模式存取權」。
- 手電筒需要相機權限。
- Wi-Fi 線條反映無線開關，讀不到網路名稱時仍顯示 Wi-Fi。首次開啟會要求位置權限以讀取 SSID，拒絕或只給概略位置仍可開面板。熱點僅在取得明確開關狀態時顯示線條，否則顯示設定入口。
- 點 Wi-Fi、Bluetooth、位置、熱點、NFC 會開啟系統設定並收起面板。無法開啟時保留面板並提示。
- 不移植舊版直接切行動資料、飛航模式、4G/WiMAX、清全 app cache、讀系統 log、把第三方桌面 widget 放進面板等功能。

## 重要檔案

```text
app/src/main/kotlin/tw/idv/samliao/quick/setting/MainActivity.kt
app/src/main/kotlin/tw/idv/samliao/quick/setting/FloatingPanelService.kt
app/src/main/kotlin/tw/idv/samliao/quick/setting/PanelPager.kt
app/src/main/kotlin/tw/idv/samliao/quick/setting/PanelStateMonitor.kt
app/src/main/kotlin/tw/idv/samliao/quick/setting/PanelTools.kt
app/src/main/kotlin/tw/idv/samliao/quick/setting/PanelHandleService.kt
app/src/main/kotlin/tw/idv/samliao/quick/setting/PanelLauncherActivity.kt
app/src/main/kotlin/tw/idv/samliao/quick/setting/PanelConfig.kt
app/src/main/kotlin/tw/idv/samliao/quick/setting/PanelEditDialogs.kt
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
