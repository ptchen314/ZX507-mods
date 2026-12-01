# Screenshots · 截圖

Taken with `screencap` on one NW-ZX507 running this kit's build of 2026-11-30. The unit's
system language is Traditional Chinese. Only the Wi-Fi name and one album cover were blanked
out; nothing else was edited.

在一台 NW-ZX507 上用 `screencap` 截的，系統是這套工具 2026-11-30 的版本，介面語言是繁體中文。截完只遮掉
Wi-Fi 名稱和一張專輯封面，其他都沒動。

## ZX507 Home · ZX507 主畫面

<p>
<img src="screenshots/home.png" width="300" alt="ZX507 Home: six entries, the volume, and the mini player">
<img src="screenshots/apps-search.png" width="300" alt="The app list filtered by the letter f">
</p>

The default home, laid out like W.music's library: Music, USB DAC, Bluetooth receiver, Sound,
Apps and Settings, then the apps you pinned, and at the bottom a mini player for W.music (title,
artist, progress, play/pause). The volume is at the top right. When a mode is on, its icon turns
gold and the entry says so. The search box opens the app list with the keyboard up; typing filters
it (right: "f"), and Enter opens the first match.

The note, magnifier and play icons are W.music's. ZX507 Home reads them from the installed W.music
at run time; this repository has no copy of them, and only these screenshots show them.

預設的主畫面，照 W.music 音樂庫的版面排：音樂、USB DAC、藍牙接收、音效、應用程式、設定，下面是你釘選的
App，最下方是 W.music 的迷你播放器（曲名、歌手、進度、播放／暫停）。右上角是目前音量。模式開著的時候，
那一項的圖示會變成金色，並標出「開啟中」。點搜尋框會打開 App 清單、跳出鍵盤，邊打邊篩（右圖輸入了「f」），
按 Enter 直接開第一個結果。

音符、放大鏡和播放鍵是 W.music 的圖示。主畫面在執行時從機器上的 W.music 讀取，repo 裡沒有這些圖檔，只在
這幾張截圖裡看得到。

## Quick Settings · 快速設定

<img src="screenshots/quick-settings.png" width="300" alt="Quick Settings with the USB DAC, BT receiver and Auto DSEE tiles">

The tiles of ZX507 Modes. USB DAC and BT receiver turn their mode on and open its page; both are
off here. Auto DSEE is on: every app at 44.1 or 48 kHz goes through DSEE Ultimate (when it is on in
Sony's Sound adjustment). Switching Auto DSEE asks first, because it takes a restart. This owner
moved the Modes tiles to the top; a new install puts them after the five standard tiles. The Low
gain tile says "Not in this build" unless the image was built with Low gain tables.

ZX507 Modes 的圖塊。點 USB DAC 或 BT receiver 會開啟該模式，並打開它的頁面，這張兩個都是關的。Auto DSEE
這裡是開著的：所有 App 的 44.1 或 48 kHz 音訊都經過 DSEE Ultimate（要在 Sony 的「聲音調整」裡打開）。
切換 Auto DSEE 前會先問你，因為要重新開機才生效。這台把 Modes 的圖塊移到了最前面；新裝的機器會排在五個
標準圖塊後面。映像檔沒有加 Low gain 表格時，Low gain 圖塊會顯示「Not in this build」。

## USB DAC

<p>
<img src="screenshots/usb-dac-off.png" width="300" alt="The USB DAC page before the DAC is turned on">
<img src="screenshots/usb-dac-on.png" width="300" alt="The USB DAC page with the DAC on, waiting for the computer to play">
</p>

The page that the USB DAC tile, or the USB DAC entry on the home screen, opens: off on the left;
on at the right, waiting for the computer to play. With the DAC on, the Walkman is the
computer's USB sound card ("ZX500 USB-DAC"). Once the computer plays, the page shows the rate
and bit depth; the volume ring follows the Walkman's keys. While it runs, USB is the sound card
only, with no adb and no file transfer.

從快速設定圖塊或主畫面的「USB DAC」打開的頁面，左邊是關閉時，右邊是開啟後、等電腦播放的樣子。開啟後
Walkman 就是電腦的 USB 音效卡（「ZX500 USB-DAC」）。電腦開始播放後，頁面會顯示取樣率和位元深度；音量圈
跟著 Walkman 的按鍵走。開著的時候 USB 只當音效卡用，adb 和檔案傳輸都不能用。

## Bluetooth receiver · 藍牙接收

<img src="screenshots/bt-receiver.png" width="300" alt="The Bluetooth receiver page waiting for a phone">

Waiting for a phone. While it waits, phones can find the Walkman ("手機可搜尋到"), so a new phone
pairs from its own Bluetooth settings. Once a phone connects, the page shows the phone, the codec
and its rate (and the bitrate for LDAC), and the track; the buttons and the Walkman's side keys
control the phone's player.

等待手機連線的畫面。等待時手機搜尋得到 Walkman（畫面上的「手機可搜尋到」），新手機直接在自己的藍牙設定裡
配對就好。手機連上後，頁面會顯示手機、編碼和取樣率（LDAC 另外顯示位元率）以及曲目；畫面上的按鈕和 Walkman
側邊按鍵都能控制手機的播放。

## Android 13 and the kernel · Android 13 與核心

<img src="screenshots/android-version.png" width="300" alt="Settings, Android version: 13, kernel 4.14.78-g69dd21e">

The Android version page in Settings: Android 13 from TrebleDroid's `ci-20230905` GSI, on this
kit's kernel `4.14.78-g69dd21e`, the one in the release
[`kernel-4.14.78-zx507-mods-1`](https://github.com/ptchen314/ZX507-mods/releases/tag/kernel-4.14.78-zx507-mods-1).

設定裡的「Android 版本」頁：TrebleDroid `ci-20230905` GSI 的 Android 13，跑在這套工具的核心
`4.14.78-g69dd21e` 上，也就是 Release
[`kernel-4.14.78-zx507-mods-1`](https://github.com/ptchen314/ZX507-mods/releases/tag/kernel-4.14.78-zx507-mods-1) 裡的那一個。

## Not shown · 沒有截圖的部分

- W.music itself: it is Sony's app, changed only by the Bluetooth codec fix.
- Low gain: it has no page of its own and has not been tested on the unit yet.

- W.music 本身：那是 Sony 的 App，這裡只修了藍牙編碼檢查。
- Low gain：它沒有自己的頁面，也還沒在機器上測過。
