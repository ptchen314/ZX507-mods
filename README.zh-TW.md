# ZX507-mods

[English](README.md) | **繁體中文**

讓 Sony NW-ZX507（NW-ZX500 系列）跑 Android 13，Sony 原本的音訊路徑照樣保留，再加上原廠沒有的功能：USB DAC、
藍牙接收（可加裝 LDAC）、所有 App 都能用的 Auto DSEE、選配的 Low gain 低增益音量曲線，還有仿 W.music 風格的
輕量桌面「ZX507 主畫面」。

<table>
  <tr>
    <td align="center"><img src="docs/screenshots/home.png" width="170" alt="ZX507 主畫面：六個項目、音量和迷你播放器"><br>ZX507 主畫面</td>
    <td align="center"><img src="docs/screenshots/quick-settings.png" width="170" alt="快速設定裡的 USB DAC、BT receiver 和 Auto DSEE 圖塊"><br>快速設定</td>
    <td align="center"><img src="docs/screenshots/usb-dac-on.png" width="170" alt="USB DAC 開啟中，等電腦播放"><br>USB DAC（開啟中）</td>
    <td align="center"><img src="docs/screenshots/bt-receiver.png" width="170" alt="藍牙接收頁面，等待手機連線"><br>藍牙接收</td>
  </tr>
</table>

每張圖的說明，以及 App 搜尋、USB DAC 關閉時和 Android 版本頁的截圖，都在 [`docs/screenshots.md`](docs/screenshots.md)。

ZX507-mods 是 [RedHatOnTop/walkman-zx507](https://github.com/RedHatOnTop/walkman-zx507)（GPL-3.0-or-later）
的修改版，以上游 commit `2db7296` 為基礎，並保留完整的上游歷史。改了什麼、為什麼改，請看 commit 紀錄，以及
[`devlog/2026-11-28.md`](devlog/2026-11-28.md)、[`devlog/2026-11-29.md`](devlog/2026-11-29.md)。

和上游一樣，**這個 repo 不提供系統映像檔**，它是一套建置工具。Sony 的 App、函式庫、開機動畫和 ramdisk，
都取自機主自己向 Sony 下載的韌體，在機主自己的電腦上修補，不會放到這裡。每個修補 Sony 檔案的步驟
都會先比對雜湊值，對不上就停止。

> **Beta 版。** 只在一台 NW-ZX507（韌體 4.06.00，series `0000`）上建置與測試。解鎖 bootloader
> **會清空播放器的資料**。不提供任何保固（GPL 第 15、16 條）。已知問題見
> [`docs/install.md`](docs/install.md#known-issues)。

## 這個分支加了什麼

| 功能 | 說明 | 位置 |
|---|---|---|
| **USB DAC** | Walkman 變成電腦的 USB 音效卡（UAC2，44.1 到 384 kHz、24-bit），從有插耳機的那個孔輸出，兩個孔都插時 4.4 mm 優先。音量由 Walkman 的按鍵控制；啟用時 W.music 會自動暫停。 | `kernel/patches/0005-*`、`usbdac/`、`gsi-init/zx507-usbdac.rc` |
| **藍牙接收** | 手機把音樂串流到 Walkman（A2DP sink、AVRCP controller）。接收頁面會顯示手機、編碼、取樣率和曲目；等待連線時，手機搜尋得到 Walkman，直接配對就好。用側邊按鍵就能控制手機播放。 | `gsi-init/zx507-btreceiver.rc`、`gsi-overlays/btreceiver/` |
| **接收端 LDAC**（可選） | 用**你自己提供**的 ZX300／WM1 韌體裡的 Sony 解碼器解 LDAC。另外拿掉了 Opus sink：不然手機每次開始播放都會自己切到 Opus，不會停在 LDAC。 | `ldac/`、`scripts/ldac-gsi.sh`、[`docs/ldac-receiver.md`](docs/ldac-receiver.md) |
| **Low gain**（可選） | Walkman One 的 ZX300 低增益音量曲線，表格由**你自己提供**；每一格音量都不會比原廠大聲。 | `tuning/`、`scripts/lowgain-gsi.sh`、`scripts/dac-table.py`、[`docs/low-gain.md`](docs/low-gain.md) |
| **Auto DSEE** | 所有 App 的 44.1／48 kHz 音訊都經過 DSEE Ultimate；48 kHz 以上的整數 PCM 以原取樣率直通。 | `gsi-init/zx507-audio.rc`、`scripts/compat-gsi.sh` 裡的 audio policy 修補 |
| **ZX507 Modes** | 一個系統 App，包含快速設定圖塊，以及 USB DAC 和藍牙接收的全螢幕頁面。 | `apps/modes/`、`scripts/modes-gsi.sh` |
| **ZX507 主畫面** | 預設桌面：W.music 的程式庫版面和迷你播放列、App 搜尋、釘選 App。實測卡頓畫格不到 1%，Launcher3 是 12.4%（見 [devlog 2026-11-29](devlog/2026-11-29.md)）。W.music 的圖示是執行時從機器上安裝的 W.music 讀取，repo 裡沒有這些圖檔，只在截圖裡看得到。 | `apps/modes/src/.../HomeActivity.java`、`WMusic.java` |
| **W.music 相容 Android 13** | W.music 檢查藍牙編碼的程式在 Android 13 會丟出例外，接藍牙耳機時播放服務就停了；建置映像檔時會把這段修掉。 | `scripts/WmusicCodecFix.java` |
| **Windows 刷機** | 從 Windows 刷入整組映像：檢查每個檔案、顯示步驟，`-KeepData` 可不清資料更新。另附一支腳本：Walkman 停在 SONY 畫面、`fastboot devices` 卻抓不到時，用它修正 bootloader 的 USB 驅動。 | `scripts/flash-install.ps1`、`scripts/fastboot-driver.ps1` |

來自上游、用途不變的部分：

| | |
|---|---|
| 核心 | Sony 4.14 GPL 原始碼加上修補（`kernel/patches/`）：Android 13 keystore 需要的 binder 功能、SELinux 主機工具的建置修正、Himax 觸控韌體等待、記憶卡 exFAT（以及本分支的 UAC2）。用原廠的版本字串建置，Sony 的 vendor 模組照樣能載入。 |
| 音訊 | Sony 的音訊 HAL 和 DSP 留在 vendor 分區。W.music 和它的原生函式庫取自韌體。它們是照 Android 9 的 `AudioTrack` 寫的，所以中間墊了一層 shim（`audio-shim/`）。 |
| 系統 | TrebleDroid ci-20230905 arm64 A/B vanilla，精簡過，加上 Sony 的 App、黑色與香檳金主題、正確顯示舊式韓文（CP949）標籤（`tag-charset/`），以及 microG。 |
| 安裝 | `scripts/make-install.sh` 從機主自己的檔案產生 `system.img`、`boot.img`、`vbmeta.img` 和 `install.json`；`scripts/make-restore.sh` 產生回到 Sony 原廠韌體用的那組檔案。 |

## 目前狀態

2026-11-29／30 在一台機器上測過：從 Windows 電腦使用 USB DAC、兩支 Android 手機的藍牙接收（包含 LDAC，
以及從接收頁面配對）、Auto DSEE、ZX507 主畫面。尚未測試：藍牙耳機輸出、和原廠比較的電池續航、Low gain。
使用的測試清單是 [`docs/test-2026-11-28.md`](docs/test-2026-11-28.md) 和
[`docs/test-2026-11-29.md`](docs/test-2026-11-29.md)。

## 建置與安裝

完整步驟和建置主機的需求在 [`docs/install.md`](docs/install.md)（英文）。簡單來說：

1. **主機**：x86_64 Linux（WSL2 也可以），約 20 GB 空間，加上指南列出的工具。
   `scripts/fetch-tools.sh` 會下載 GSI 和主機工具，每個都以 sha256 鎖定。
2. **你自己的韌體和金鑰**：ZX500 系列的 Sony `.UPG`（`scripts/fetch-firmware.sh`），以及從你自己播放器
   取出的 `icx_nvp.cfg`（`scripts/capture-device.sh`）。金鑰請自行保管，不要外流。
3. **核心**：到 Release
   [`kernel-4.14.78-zx507-mods-1`](https://github.com/ptchen314/ZX507-mods/releases/tag/kernel-4.14.78-zx507-mods-1)
   下載 `Image-zx507-4.14.78-mods-1`（修補 0001 到 0005 都在裡面，完整原始碼放在同一頁），或照
   [`docs/install.md`](docs/install.md#2-the-kernel) 從 Sony 的 GPL 原始碼自己編。上游的
   `kernel-4.14.78-zx507-1` 少了修補 0005，USB DAC 不能用。
4. **映像檔**：

   ```
   RELEASE=1 [KEEP_SU=1] [LDAC_DECODER=<libldacBTBC.so>] [LOW_GAIN_TABLES=<dir>] \
       scripts/make-install.sh <file.UPG> <icx_nvp.cfg> <gsi.img.xz> <kernel-Image> \
       <stock-dir> <out-dir>
   ```

   用 `LDAC_DECODER=` 或 `LOW_GAIN_TABLES=` 建出的映像檔含有你提供的檔案，**請只給自己用**。
5. **刷機**：在 Windows 上用 platform-tools **r35.0.2**（37.x 刷 `system_b` 會失敗）。把
   `scripts/flash-install.ps1` 複製到 `<out-dir>`，第一次執行
   `powershell -ExecutionPolicy Bypass -File flash-install.ps1 -Unlock`（會清空播放器），之後換新版本時
   改用 `-KeepData`，不會清資料。Android 13 裝在 slot **b**，Sony 原廠韌體留在 slot a。

[Walkman Manager](https://github.com/RedHatOnTop/walkman-manager) 可以用圖形介面一步步安裝上游版本；
本分支新增的功能需照上面的方式手動建置。回到原廠韌體：見 [`docs/install.md`](docs/install.md#back-to-stock)。

## 目錄結構

| 路徑 | 內容 |
|---|---|
| `scripts/make-install.sh`、`make-restore.sh` | 入口：安裝，以及回到原廠。 |
| `scripts/build-image.sh`、`scripts/*-gsi.sh` | 系統映像檔，每個步驟一支腳本。 |
| `scripts/unpack-stock.sh`、`decrypt-upg.sh`、`extract-partition.py` | Sony 的 `.UPG`：解密、驗證、解出分區。 |
| `scripts/flash-install.ps1`、`fastboot-driver.ps1` | 從 Windows 安裝。 |
| `kernel/` | 從 Sony GPL 原始碼建置核心、核心修補、發布打包、重新封裝 boot 映像。 |
| `apps/modes/` | ZX507 Modes：圖塊、模式頁面、ZX507 主畫面。 |
| `apps/setup/`、`apps/volumedial/`、`apps/a55ui/` | 上游的首次開機設定、音量轉盤，以及把 NW-A55 原生介面做成 App 的實驗。 |
| `usbdac/` | USB DAC 的 bridge 和啟動／停止腳本。 |
| `ldac/` | 給 Android 13 sink 用的 LDAC 轉接層，以及一支 32 位元輔助程式，負責執行你提供的解碼器。 |
| `tuning/` | Low gain 的載入程式和主機端測試。 |
| `audio-shim/`、`tag-charset/`、`compat-scale/`、`microg/` | 其他放進映像檔的程式碼。 |
| `gsi-init/`、`gsi-overlays/`、`gsi-etc/`、`gsi-debug/` | init 腳本、資源 overlay、除錯版的包裝程式。 |
| `kit/`、`firmware/`、`gsi/` | 用來驗證輸入檔的雜湊值。 |
| `docs/` | 安裝指南、功能說明、截圖、測試清單、分析文件。 |
| `devlog/` | 依日期記錄嘗試過什麼、哪些成功、哪些失敗。 |

## 引用與致謝

下表是這個專案用到的外部專案。上游 walkman-zx507，以及改寫進 `usbdac/` 和核心修補 0005 的 ZX500-USB-DAC
程式碼在這個 repo 裡；其他都不在，腳本會從原本的來源下載並比對雜湊值，或請機主自己準備。

| 專案 | 用途 | 授權 |
|---|---|---|
| [RedHatOnTop/walkman-zx507](https://github.com/RedHatOnTop/walkman-zx507) | 本工具的基礎；`scripts/fetch-tools.sh` 下載的 `prebuilt-2` 是它的發布檔 | GPL-3.0-or-later |
| [RedHatOnTop/walkman-manager](https://github.com/RedHatOnTop/walkman-manager) | 上游版本的圖形化安裝工具 | 見該專案 |
| [TrebleDroid](https://github.com/TrebleDroid/treble_experimentations) | Android 13 GSI，`ci-20230905` arm64 A/B vanilla | AOSP 各授權 |
| [Android Open Source Project](https://source.android.com/) | Android 13；`avbtool`；`libldac`（LDAC 測試用的編碼器）；建置核心用的 aarch64-linux-android-4.9 GCC | Apache-2.0、GPL-2.0 |
| [remove/ZX500-USB-DAC](https://github.com/remove/ZX500-USB-DAC) | UAC2 gadget（核心修補 0005）和 USB DAC bridge，改寫於 `usbdac/` | GPL-2.0 |
| [tinyalsa](https://github.com/tinyalsa/tinyalsa) | bridge 存取 ALSA，靜態連結，鎖定 commit | BSD-3-Clause |
| [microG](https://github.com/microg/GmsCore) | Google 服務替代品，v0.3.17 及其配套 App | Apache-2.0 |
| [Aurora Store](https://f-droid.org/packages/com.aurora.store/)（F-Droid） | 映像檔內的 App 商店 | GPL-3.0 |
| [Firefox for Android](https://archive.mozilla.org/pub/fenix/releases/) | 映像檔內的瀏覽器 | MPL-2.0 |
| [smali/dexlib2](https://github.com/JesusFreke/smali) 2.5.2、Guava | 建置時修補 DEX 程式碼 | BSD-3-Clause、Apache-2.0 |
| [Debian](https://www.debian.org/) `busybox-static`、`qemu-user` | 除錯版的 shell 工具；在建置主機上執行 arm64 程式（odex、測試） | GPL-2.0 |
| [Eclipse Temurin](https://adoptium.net/) JDK 11 | `apps/a55ui` 的工具鏈 | GPL-2.0 with Classpath Exception |
| Android SDK、NDK r27c、platform-tools r35.0.2 | 建置 App 和原生程式；刷機 | Android SDK License |
| Sony：NW-ZX500 韌體、[GPL 原始碼](https://prodgpl.blob.core.windows.net/download/Audio/20211022/gpl_source.tgz)、W.music、Sound adjustment、LDAC 解碼器 | 由各機主自行提供，在自己電腦上修補，**不會放進這個 repo** | Sony 所有 |
| Walkman One（ZX300） | Low gain 表格的來源；由機主自行提供，**不在這個 repo** | 原作者所有 |

## 授權

ZX507-mods 沿用上游的授權：我們的程式碼和文件採用 **GNU General Public License v3.0 or later**
（[`LICENSE`](LICENSE)）。依 GPL 第 5 條聲明：本專案是 walkman-zx507 的修改版，自 2026-11-28 起修改，
修改內容為 `2db7296` 之後的 commit。

- `kernel/patches/` 的核心修補改的是 Linux 核心，因此和核心一樣採 **GPL-2.0**（0004 的 exFAT 驅動為
  GPL-2.0-or-later）。公開發布核心 `Image` 時，必須附上完整對應的原始碼（`kernel/release.sh`），
  Release `kernel-4.14.78-zx507-mods-1` 就是這樣發布的。
- `usbdac/`（bridge、它的 tinyalsa 修補，以及改寫自它的 `zx507-usbdac.sh`）和核心修補 0005 來自
  remove/ZX500-USB-DAC，和該專案一樣採 **GPL-2.0**。bridge 靜態連結 tinyalsa（BSD-3-Clause）。
- `ldac/` 採 **Apache-2.0**，和會載入這個轉接層的 AOSP 藍牙堆疊一樣，測試用的 AOSP LDAC 編碼器也是這個
  授權。它的輔助程式在執行時才載入 Sony 的解碼器，解碼器本身不在這裡。

Sony 的韌體、App、函式庫、圖示和映像檔屬於 Sony，這裡的授權都不適用，它們也不在這個 repo 裡；用它們建出
的任何東西都不得散布。主畫面截圖裡看得到三個 W.music 圖示，它們一樣屬於 Sony。每位機主自行準備韌體檔，
以及從自己播放器取出的金鑰。

Sony、Walkman、W.music、LDAC 和 DSEE 是 Sony Group Corporation 的商標。本專案與 Sony 無關，也未經
Sony 認可。
