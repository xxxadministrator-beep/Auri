<p align="center">
  <img src="app/src/main/res/mipmap-xxxhdpi/ic_launcher.png" width="116" alt="聆光 Auri 图标" />
</p>

<h1 align="center">聆光 · Auri</h1>

<p align="center">
  <b>通用 Android 蓝牙音频伴侣 · 软件内一键更新 · 9大协议硬件降噪 · 系统时钟双托管闹钟 · 3D 旋转展示 · 全局调音</b>
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Platform-Android%209%20~%2017-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android 9~17" />
  <img src="https://img.shields.io/badge/Language-Kotlin%202.2-7F52FF?style=flat-square&logo=kotlin&logoColor=white" alt="Kotlin 2.2" />
  <img src="https://img.shields.io/badge/UI-Jetpack%20Compose-4285F4?style=flat-square&logo=jetpackcompose&logoColor=white" alt="Jetpack Compose" />
  <a href="https://github.com/xxxadministrator-beep/Auri/releases/tag/v2.2.7">
    <img src="https://img.shields.io/badge/Latest-v2.2.7-0EA5E9?style=flat-square" alt="Latest v2.2.7" />
  </a>
  <a href="https://gitee.com/xxxadministrator/Auri">
    <img src="https://img.shields.io/badge/Mirror-Gitee-C71D23?style=flat-square&logo=gitee&logoColor=white" alt="Gitee 镜像" />
  </a>
</p>

<p align="center">
  <a href="https://github.com/xxxadministrator-beep/Auri/releases/latest/download/Auri-v2.2.7-debug.apk">
    <img src="https://img.shields.io/badge/%E2%AC%87%EF%B8%8F%20GitHub%20%E7%9B%B4%E6%8E%A5%E4%B8%8B%E8%BD%BD%20APK-Auri%20v2.2.7-10B981?style=for-the-badge" alt="GitHub 直接下载 Auri v2.2.7 APK" />
  </a>
  &nbsp;
  <a href="https://github.com/xxxadministrator-beep/Auri/releases/latest">
    <img src="https://img.shields.io/badge/%F0%9F%93%A6%20GitHub%20Releases-全部版本-2563EB?style=for-the-badge" alt="GitHub Releases" />
  </a>
  &nbsp;
  <a href="https://gitee.com/xxxadministrator/Auri/releases">
    <img src="https://img.shields.io/badge/%F0%9F%87%A8%F0%9F%87%B3%20Gitee%20%E5%9B%BD%E5%86%85%E9%95%9C%E5%83%8F-Releases-C71D23?style=for-the-badge" alt="Gitee 国内镜像" />
  </a>
</p>

---

**聆光（Auri）** 是一款专为 Android 平台打造的开源蓝牙音频伴侣应用，采用 **Kotlin + Jetpack Compose** 原生开发，全面适配 **Android 9 ～ Android 17**。

不挑品牌、无需官方 App、无广告、无后台云端追踪——只要是标准蓝牙耳机或音响（Classic BR/EDR、BLE、LE Audio），连接后即可体验开盒 3D 弹窗、五类设备 3D 立体旋转展示、无边框自然光艺画廊、系统日历双向同步与后台直启闹钟、全局 64 段调音、双层安全音量硬上限、高德/百度/腾讯/花瓣地图寻物、声波清灰及本地佩戴统计。

---

## 📥 下载与安装（普通用户 30 秒搞定）

> 不懂代码也没关系，**不需要下载源码**，直接下载 `.apk` 安装包即可使用。

### 第 1 步：选择下载渠道
- **GitHub 直链下载（最新 v2.2.7）**：👉 [**点击直接下载 `Auri-v2.2.7-debug.apk`（约 26.9 MB）**](https://github.com/xxxadministrator-beep/Auri/releases/latest/download/Auri-v2.2.7-debug.apk)
- **GitHub 版本页**：[**https://github.com/xxxadministrator-beep/Auri/releases/latest**](https://github.com/xxxadministrator-beep/Auri/releases/latest)（在 Assets 中下载 `.apk`）
- **Gitee 国内仓库与镜像**：[**https://gitee.com/xxxadministrator/Auri**](https://gitee.com/xxxadministrator/Auri) · [**Gitee Releases**](https://gitee.com/xxxadministrator/Auri/releases)（适合国内网络浏览源码与查看镜像发布）

> **文件校验（SHA-256）**：`062EDBB2F68919882250301E53F26618892A63DA6FEBA2EA27DBBEDF820F739C`

### 第 2 步：安装到手机
1. 下载完成后，在浏览器下载列表或「文件管理 → 下载」中找到 `Auri-v2.2.7-debug.apk` 点击安装。
2. 若系统提示 **「允许安装来自此来源的应用」** 或 **「未经应用商店检测 / 开发者未实名认证」**，请选择 **「允许 / 继续安装」**——聆光是完全开源免费的个人项目，未上架商业应用商店，全部源码均在 GitHub 与 Gitee 公开可查。
3. **软件内直接在线更新（v2.2.6 起支持）**：从 `v2.2.6` 开始，后续发布新版本时软件会自动检测（优先走 Gitee 国内源，GitHub 兜底），点击即可在应用内下载并同签名覆盖安装，无需手动卸载旧版，本地统计与设置全部保留。
4. **⚠️ 旧版签名冲突提示**：仅当你此前安装的是早期 `v2.1.1-release.apk`（正式签名）时，覆盖安装 `v2.2.7-debug.apk` 会提示 **「已安装签名冲突的应用」**，请**先卸载旧版**（若手机开启了「访客 / 应用分身 / 子用户」，也请确认子空间内无残留）后再安装新版一次；后续版本均可直接在软件内覆盖升级。

### 第 3 步：首次打开建议授权（约 15 秒）
1. **附近设备（蓝牙）**：读取耳机/音响连接状态、设备类型与分耳电量。
2. **悬浮窗权限（推荐）**：支持在桌面及其他 App 上方弹出开盒 3D 弹窗、久戴与日程提醒卡片。
3. **通知权限**：接收闹钟、日程、久戴与连接提醒。
4. **位置权限（可选）**：首页实时天气与查找耳机最后断开位置记录。
5. **日历权限（可选）**：在「统计」页读取手机系统日历未来 7 天日程，并将新建日程同步写入系统日历。
6. **后台闹铃放行（强烈推荐）**：进入 **统计 → 日程与提醒**，若看到 **「去开启」** 提示条，一键授予「忽略电池优化 / 允许全屏闹铃通知」；OPPO / 真我 / 一加（ColorOS）、小米、vivo 等机型建议同步开启 **允许自启动** 与 **允许完全后台行为**，确保熄屏或划掉后台也能准点响铃。

### ❓ 常见问题
- **支持哪些设备？** 支持 **Android 9 ～ Android 17** 手机（暂不支持 iPhone），支持任意标准蓝牙音频设备。
- **GitHub 下载慢怎么办？** 若微信/QQ 内置浏览器打不开，请点击右上角 **「在系统浏览器中打开」**，或切换网络后重试，也可前往 [Gitee 仓库](https://gitee.com/xxxadministrator/Auri) 获取国内镜像信息。

---

## ✨ 核心产品功能（v2.2.7）

### 1. 五类蓝牙设备统一记录、管理与 3D 立体旋转展示
- **硬件级分类识别 + 扩展品牌词库**：自动识别 **盒装无线（TWS_CASE）**、**头戴式（OVER_EAR）**、**双耳塞（EARBUDS）**、**通用耳机 / 颈挂（GENERIC）**、**音响（SPEAKER）**（覆盖 Marshall、JBL Flip/Charge、HomePod、Sonos、小爱、天猫精灵、小度、颈挂等）。
- **独立 3D 实体建模与实时转台**：五类设备均拥有独立 3D 网格与 Blinn-Phong 三灯渲染，设备页顶层卡片支持持续 3D 旋转并与左右拖拽偏航联动；在「管理设备」切换设备类型时上方实时预览 3D 旋转模型。
- **全能设备管理**：统一记录时长、分时段分布、音量均值与个人纪录，支持 **重命名、手动修改 3D 类型、排序、合并设备、批量删除（全选 + 二次确认）**。
- **客观硬件边界说明**：所有走标准 `A2DP / HFP / LE Audio` 的设备均可统一记录与管理；左右耳/盒独立电量仅对支持 BLE GATT `0x180F`、Android Metadata、Huawei FreeBuds SPP、OPPO/一加欢律 OPOv1 SPP 或 Apple/OPPO/Fast Pair 广播的耳机有效（音响与普通颈挂仅上报整机电量或无电量）；降噪/通透开关已内置 10 套主流品牌硬件协议，其他未公开私有协议的机型暂无法直接写入模式；分贝值为基于手机媒体音量的估算值。

### 2. 无边框自然光艺画廊（纯视觉无音效）
- 设备页顶部彻底告别厚重视频边框，采用 **AGSL `RuntimeShader`（API 33+）+ Canvas 降级（API 28–32）** 全幅无边框渐隐光艺，随下方设备卡片滑动实时拖拽并带惯性漂移：
  - **极光 · 极地极光之幻**：三层高清晰锐利垂直光丝与磁光下沿核心带，翡翠绿 → 青碧 → 极地紫罗兰流动渐变，深浅色主题双适配。
  - **星轨 · 深空星轨之慢**：复刻斜向 25° 紫粉蓝宝石银河云雾、115 条渐隐发光星流轨迹与斜交细锐流星/卫星光带。
  - **自定义**：支持用户导入静音循环视频（≤12 秒）或图片，**无边框四向渐隐溶边** 直接融入页面背景。

### 3. 系统时钟 & 系统日历双托管闹钟提醒
- **系统时钟 & 系统日历双托管**：标准闹钟通过 `AlarmClock.ACTION_SET_ALARM`（`EXTRA_SKIP_UI=true`）静默托管至手机系统时钟，日程提醒写入系统日历 `CalendarContract.Reminders`——即使在 ColorOS / MIUI / HyperOS 等系统上划掉后台或强停应用，仍由系统按时响铃提醒。
- **系统日历双向集成**：自动评分筛选手机中最合适的可写主日历（自动跳过生日/节假日/隐藏订阅账户，必要时自动创建本地「聆光日程」），读取未来 7 天日程，支持一键将新建提醒同步写入系统日历并点击「已同步日历·查看」直跳系统日历详情。
- **前台直启兜底引擎**：针对秒抢闹钟或特殊场景，由 `AlarmManager.setAlarmClock(...)` **直接通过 `PendingIntent.getForegroundService` 拉起前台播放服务**，配合 `USE_FULL_SCREEN_INTENT` 锁屏全屏闹铃界面。
- **完整「新建闹钟」功能**：
  - 顶部悬浮胶囊 **`取消` | `新建闹钟` | `完成`** 与实时倒计时副标题。
  - 吸附式滚动滚轮选择器（`时 / 分`，秒抢模式自动展开 `秒` 滚轮）。
  - 四种模式：**`响一次` | `工作日` | `秒抢闹钟` | `自定义`**（周一至周日多选 + 列表独立开关）。
  - 分组设置：**`闹钟名称`**、**`铃声`**（直跳系统铃声选择器）、**`振动`**（默认振动 / 强力脉冲 / 心跳节拍 / 轻柔渐强 / 关闭振动）、**`稍后提醒`**（开关 + 间隔 3/5/10/15 分钟 + 次数 1/3/5/10 次）。
- **日程提醒自定义提前量**：1 分钟分度滚轮选择器，快捷时间（15分钟后 / 30分钟后 / 1小时后），**提前提醒** 提供 **`准点` | `提前10分` | `提前30分` | `自定义`（1～180 分钟步进微调）**。

### 4. 软件内一键在线更新
- **双源自动检测**：内置更新检查器，优先访问 Gitee 国内源（`gitee.com` Releases API），GitHub 作为兜底源。
- **应用内下载与覆盖升级**：检测到新版本后弹窗展示更新日志、实时下载进度条、APK 完整性校验，并通过 `FileProvider` 直接拉起系统安装器同签名覆盖升级，无需卸载旧版或丢失数据；在「今天」页或设置中也可随时手动检查更新。

### 5. 开盒 3D 弹窗、五重电量采集与 10 大协议硬件降噪
- **五层免进软件唤醒机制**：`CompanionDeviceService` + 静态广播冷启守护 + 划卡保活 + 品牌直达自启动引导 + 顶部横幅兜底。
- **自定义弹窗壁纸**：支持相册图片与 ≤8 秒自动截取静音循环视频壁纸。
- **五重协议读电量**：BLE GATT `0x180F/0x2A19` 顺序多特征读取 + BLE 广播解析（含 Apple、OPPO `0x079A` / 一加 `0x072F`、Fast Pair）+ HFP 厂商指令（含 `+VDBTY`）+ Android Metadata + 系统广播。
- **10 大品牌硬件降噪 / 通透协议开关（含 OPPO / 一加 / 真我欢律 OPOv1 & 华为 FreeBuds SPP）**：原生支持 **OPPO / OnePlus / realme 欢律（含 Enco X2 充电盒电量、开盖重查与降噪/通透切换 + Fast Pair 只读电量兜底）、Huawei FreeBuds SPP、Apple AirPods (AAP)、Sony MDR (V1/V2)、Samsung Buds、Bose BMAP、Soundcore、Nothing Ear、Qualcomm GAIA、Xiaomi MMA** 共 10 套硬件协议，在首页与设备详情页提供触感切换开关（降噪 / 通透 / 关闭）。

### 6. 双层安全音量硬上限 & 久戴护耳提醒
- **双层安全音量守护**：高频动态守护（播放时 120ms / 空闲时 400ms）+ 瞬时数字前置衰减（最高 −36 dB），防止按音量键或连接瞬间突破上限产生爆音。
- **自定义久戴提醒**：内置 30 / 60 分钟快捷档与任意时长自定义，超时后震动 + 通知 + 悬浮卡片提醒，摘机休息 3 分钟自动清零。

### 7. 全链路全局调音、10 段全频均衡器（20Hz–20kHz）与空间音效
- **全局 10 段均衡器 + 「游戏」预设**：覆盖 **32Hz / 64Hz / 125Hz / 250Hz / 500Hz / 1kHz / 2kHz / 4kHz / 8kHz / 20kHz**，内置默认 / 流行 / 摇滚 / 人声 / 低音 / **游戏（听声辨位：抑制爆炸轰头、突出脚步声与声场空气感）**；底层基于 Android `DynamicsProcessing` + 64 段 RBJ 滤波拟合（覆盖 20Hz–20kHz）+ 前置衰减与 `-0.5 dB` 限幅器，对音乐、视频与游戏全局生效，旧版 5 段自定义曲线自动无损迁移。
- **6 频段左右耳纯音测听 & 声道平衡**：48kHz 汉宁窗防爆音，切屏/锁屏自动静音，自动生成左右耳独立补偿曲线。
- **空间音效**：协同系统原生 `Spatializer` 与头部追踪，普通耳机提供全局影院/音乐厅声学优化。

### 8. 中国主流地图寻物 & 声波清灰排水
- **精准纠偏寻物**：内置地图自动执行 WGS-84 → GCJ-02 纠偏（海外自动切换 OpenStreetMap），支持一键唤起 **高德地图 / 百度地图（BD-09） / 腾讯地图 / 华为花瓣地图** 及通用 `geo:` 应用；近场寻物支持左/右/双耳独立发声。
- **零串扰声波清灰 / 排水**：直连低延迟 48kHz 通道，165Hz 振动排水与高频扫频清灰，支持单耳独立清理。

### 9. Apple iOS 26 液态玻璃美学 & 本地数据统计
- **AGSL 液态玻璃折射导航栏**，完整适配浅色（`#F2F2F7`）与深色（`#080A10`）主题。
- 本地 SQLite 离线记录日 / 周 / 月 / 全部佩戴时长（跨小时精准拆分），首页实时天气 + 今日时段组合图，统计页本周交互式平滑贝塞尔折线图。

---

## 技术栈与项目结构

- **技术栈**：Kotlin 2.2 · Jetpack Compose（Material 3）· Coroutines / StateFlow · AGSL `RuntimeShader` · SQLite
- **SDK 范围**：`compileSdk = 37` · `targetSdk = 37` · `minSdk = 28`（Android 9 ～ 17）
- **目录结构**：
  ```text
  app/src/main/java/com/example/calmbuds/
  ├── MainActivity.kt              # 入口、权限申请、系统铃声选择与后台闹铃引导
  ├── audio/                       # 64段RBJ均衡器、测听、声波清灰、寻物、双层安全音量守护、空间音效
  ├── bluetooth/                   # 蓝牙监控、五重电量采集、音频设备分类识别、ANC控制、伴侣唤醒、配对
  ├── data/                        # SQLite 佩戴数据库、日历日程仓库、天气与定位记录
  ├── model/                       # 耳机/音响、日历/闹钟、均衡器、统计等数据模型
  ├── service/                     # 前台闹铃服务、AlarmManager调度、桌面3D弹窗、自定义壁纸/光效存储
  ├── ui/                          # 今天/统计/设备页、新建闹钟/日程抽屉、全屏闹铃界面、3D转台、自然光艺
  └── util/                        # WGS-84/GCJ-02/BD-09 坐标纠偏与国内主流地图导航唤起
  ```

---

## 开发者本地编译

1. 安装 **Android Studio**，配置 **JDK 17** 与 **Android SDK 37 / build-tools 36.0.0**。
2. 克隆仓库（GitHub 或 Gitee 任选）：
   ```bash
   # GitHub
   git clone https://github.com/xxxadministrator-beep/Auri.git
   # Gitee 国内镜像
   git clone https://gitee.com/xxxadministrator/Auri.git
   ```
3. 构建 Debug 安装包：
   ```bash
   ./gradlew :app:assembleDebug
   ```
4. 如需构建正式签名 Release APK，在根目录 `keystore/calmbuds-release.jks` 放置签名文件，并设置环境变量 `CALMBUDS_STORE_PASS`、`CALMBUDS_KEY_PASS`（可选 `CALMBUDS_KEY_ALIAS`，默认 `calmbuds`）后执行 `./gradlew :app:assembleRelease`。

---

## 权限与隐私说明

聆光（Auri）**无广告、无后台追踪、无麦克风录音权限**，所有佩戴统计、听感曲线、闹钟与提醒均仅保存在本机：
- **蓝牙 / 附近设备**：读取连接状态、设备分类与电量。
- **悬浮窗 / 全屏提醒 / 精确闹钟**：桌面开盒 3D 弹窗、锁屏全屏闹铃与准点后台提醒。
- **日历权限（可选）**：读取未来 7 天日程与同步新建提醒到系统日历。
- **定位权限（可选）**：首页天气与查找耳机最后断开位置。
- **联网域名**：仅在刷新天气（`api.open-meteo.com`；无定位时 `get.geojs.io` / `ipwho.is`）、加载地图瓦片（`webrd0*.is.autonavi.com` / `tile.openstreetmap.org`），以及检查软件更新（只读请求 `gitee.com` Gitee Releases API 优先、`api.github.com` GitHub Releases API 兜底，用户确认更新时下载对应发行版 APK）时发起请求。

---

## 开源许可

本项目基于 [MIT License](LICENSE) 开源。
