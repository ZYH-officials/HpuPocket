<div align="center">

<img src="docs/banner.png" alt="HpuPocket · 河理课表" width="100%">

[![Release](https://img.shields.io/github/v/release/ZYH-officials/HpuPocket?style=flat&label=release)](https://github.com/ZYH-officials/HpuPocket/releases)
[![License](https://img.shields.io/badge/license-MIT-blue?style=flat)](LICENSE)
[![Android](https://img.shields.io/badge/Android-12%2B-3ddc84?style=flat&logo=android&logoColor=white)](#兼容与平台)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.5.0-7f52ff?style=flat&logo=kotlin&logoColor=white)](#构建)
[![Compose](https://img.shields.io/badge/Jetpack%20Compose-Miuix-4285f4?style=flat&logo=jetpackcompose&logoColor=white)](#构建)

河南理工大学（HPU）学生的原生课表 App，个人开源项目。
把教务、实验平台、图书馆与作业平台等分散的网页系统，整理成一个常用数据可离线查看的 Android 应用。

</div>

> 非学校官方应用。课表、考试、成绩、图书馆预约等数据与操作结果均以对应的源平台为准。

> 本项目为 AI 辅助开发项目：代码与文档主要由 AI 编写，人工负责需求、核验与发布。

## 下载安装

到 [Releases](https://github.com/ZYH-officials/HpuPocket/releases) 下载与版本对应的 APK，Android 12（API 31）及以上可直接安装：

| 包名 | 说明 | 下载位置 |
|---|---|---|
| `HpuPocket-<完整版本号>.apk` | 稳定版（`main` 分支），例：`HpuPocket-3.3.0.apk` | [正式发行版](https://github.com/ZYH-officials/HpuPocket/releases/latest) |
| `HpuPocket-<完整版本号>.apk` | 开发版（`dev` 分支），例：`HpuPocket-3.3.0-dev.1.apk`，设置页多开发者选项 | 预发行版（Releases 页标 Pre-release） |

- 安装包使用正式签名；同签名版本可直接覆盖升级并保留登录态与缓存，从旧的 debug 签名包或其他签名包升级需先卸载重装，这会清除应用本地数据
- 小米、华为、OPPO、vivo 等机型建议按应用内提示开启**电池优化白名单**与**自启动**，并为课程提醒允许通知和精确闹钟，否则提醒可能被系统推迟或拦截
- 应用内更新会核对安装包大小、SHA-256 与 APK 签名；首次从应用内安装更新时，需要按系统提示允许“安装未知应用”

## 功能

| 模块 | 说明 |
|---|---|
| 课表 | 教务理论课与实验平台实验课自动合并（来源可选“教务 + 实验”或“仅教务”），含教室、教师、周次；可切换查看其它学期的教务课表；当前周显示当前时间线；已缓存课表可离线查看 |
| 首页 | 正在上课 / 下节课状态、提醒中心（作业、考试、公告，无提醒时显示闲话）、快捷入口、宿舍电量与一言（来源可选） |
| 首次导引 | 分页导引选择入学年级、称呼、主题与课表来源；学期列表只保留入学后的学期，设置页可修改称呼与一言来源 |
| 考试 / 成绩 | 考试安排与倒计时、当前及历史学期成绩查询 |
| 空闲教室 | 按日期、楼栋查询空闲教室：全天空闲徽章、当前节高亮、空闲节次统计 |
| 图书馆 | 查询空闲座位与座位图（空闲、暂离、占用、停用、馆内五种显示），支持靠窗 / 电源 / 电脑筛选、当前预约、历史与违约记录；支持选座新建预约，并可在“我的预约”中按服务端状态最终确认取消、AWAY 后返回和提前结束。当前官网公开部署未开放暂离 / 续约入口，预约与操作结果以服务端为准 |
| 宿舍电量 | 微后勤扫码登录，查看房间余额与近 14 天用电记录（只查询，不充值） |
| 作业 | 作业平台待提交汇总（第三方服务，账号单独填写） |
| 提醒 | 上课提醒（精确闹钟与每日自愈重排）、每周课表概览、开机恢复 |
| 桌面小组件 | 最小 2×2、横竖可调，今日课程可滚动，附明日预告 |
| 公告 | 首页入口，支持历史公告与未读标记 |
| 更新 | 手动检查 GitHub Releases；应用内下载安装包（并发测速、8 路分段并行、自定义镜像、断点续传、SHA-256 与签名校验） |
| 会话 | 学校 CAS 会话过期后自动重新登录；退出学校账号会清理学校会话与课表缓存 |
| 诊断 | 用户主动导出脱敏日志（不含密码与原始响应），方便反馈问题 |

## 兼容与平台

- 最低 Android 12（API 31）；`targetSdk 37`，`compileSdk 37.2`
- 上课提醒使用通知、精确闹钟、开机恢复和电池优化白名单权限；不授予精确闹钟权限时，提醒可能无法准时送达
- 微后勤电量使用微信扫码登录，会话独立于学校 CAS 登录；退出学校账号不会自动退出电量会话，可在电量页单独退出
- 图书馆首次到馆签到仍需通过闸机或自助预约机完成，本应用不提供代签到，也不能在线提交仅供馆内触屏机预约的座位

## 分支

| 分支 | 说明 |
|---|---|
| `main` | 稳定版，面向日常使用，隐藏开发者选项 |
| `dev` | 开发版，设置页含开发者选项（测试通知、模拟会话过期等） |

## 构建

- 需要 Android Studio 及 Android SDK Platform 37（项目使用 `compileSdk 37.2`）；Gradle Wrapper 固定为 Gradle 9.6.0
- `gradle/gradle-daemon-jvm.properties` 指定 JDK 25，配置中的 Foojay 解析器会在联网构建时解析对应工具链；离线构建需预先准备相同 JDK、Android SDK 与依赖缓存
- 核心版本以 [`gradle/libs.versions.toml`](gradle/libs.versions.toml) 为准：Android Gradle Plugin 9.5.3、Kotlin 2.5.0、Compose BOM 2026.12.00、Miuix 0.9.5-rc06、OkHttp 4.12.0、Kotlin Coroutines 1.9.0、ZXing 3.5.3、Material Color Utilities 6.1.0
- 在 Android Studio 中打开项目，或运行 `./gradlew assembleRelease`（Windows 使用 `.\gradlew.bat assembleRelease`）
- 仓库不包含签名密钥。根目录放置 `keystore.properties`（`storeFile`、`storePassword`、`keyAlias`、`keyPassword`，已 gitignore）即可使用正式签名；未配置时自动回退到 debug 签名，方便克隆后直接编译
- 正式签名与 debug 签名互不兼容；更换签名必须卸载重装，会清除登录态与本地缓存

## 项目结构

```text
app/src/main/java/com/hpu/timetable/
├── data/       教务(jw)、实验(lab)、作业(hw)、微后勤(whq)、图书馆(lib)协议、缓存与认证
├── notify/     精确闹钟提醒、每日自愈重排、开机恢复
├── update/     GitHub 更新检查、镜像并发测速、分段下载与 APK 校验
├── widget/     桌面课程小组件（RemoteViews）
├── ui/         Compose / Miuix 界面：课表、首页、考试、成绩、教室、图书馆、电量、作业、公告、设置、关于
├── MainActivity.kt
└── TimetableApp.kt   日志与崩溃记录
```

## 数据来源

- 教务系统（学校 CAS）：课表、考试、成绩、空闲教室
- 实验平台：实验课表与上课地点，支持自动获取与网页导入
- 图书馆座位系统（`seatlib.hpu.edu.cn`）：空余座位、我的预约、历史与违约记录，以及用户最终确认后的预约与开放的管理操作
- 微后勤：微信扫码登录后的房间余额与近 14 天用电记录
- 作业平台（`smartestu.cn`，第三方服务）：待提交作业，账号单独填写
- GitHub Releases 与可配置下载镜像：应用更新安装包及校验信息
- 本仓库公开公告文件：应用公告，读取失败时使用上次成功缓存或内置内容
- 一言（`hitokoto.cn`）：首页短句，失败时使用内置句子

## 隐私与数据

- 学号与密码仅在用户选择“记住密码”时经 Android Keystore 加密后保存于本机，可在登录页关闭；应用没有自建数据收集服务器
- 认证、查询与业务操作会直接向对应的学校系统或第三方平台发送完成该功能所必需的数据；图书馆预约及取消、返回、提前结束均只在用户最终确认后按服务端状态严格单次提交，结果不明时先只读核验
- 学生课表、成绩、空闲教室、座位与预约信息等缓存保存在本机；公告只从本仓库公开文件读取，不上传本机数据
- 退出学校账号会清除学校相关会话、图书馆会话与课表等缓存；微后勤扫码会话独立保存，不会随学校账号退出而清除，可在电量页单独退出。卸载应用会清除全部应用本地数据
- 事件日志只保存在本机；仅由用户主动导出脱敏日志文件，日志不含密码与原始响应；应用内更新会访问 GitHub 或第三方下载镜像以获取公开安装包

## 已知限制与反馈

- 本项目是非官方个人项目，学校系统调整、验证码或服务端策略变化可能导致部分功能暂时不可用，结果以源平台为准
- 图书馆验证码开启时不会在应用内自动提交，会引导用户前往官网完成；当前官网未开放暂离与续约入口，应用相应功能也不会开放
- 图书馆功能面向 `seatlib.hpu.edu.cn` 座位系统，暂未覆盖研讨间；更新检查为手动触发，镜像下载依赖第三方节点可用性
- 遇到问题时请在 [GitHub Issues](https://github.com/ZYH-officials/HpuPocket/issues) 反馈，并附上应用版本、设备型号、复现步骤与脱敏日志；请勿公开密码、验证码、Cookie、Token 或原始响应

## 致谢

- **构建依赖**：Jetpack Compose / AndroidX、[Miuix](https://github.com/compose-miuix-ui/miuix)（Apache-2.0）、OkHttp、Kotlin Coroutines、ZXing、Material Color Utilities
- **思路、界面与协议参考**：[ZZUPocket](https://github.com/3beuml/ZZUPocket)（MIT，协议与架构思路参考）、[HuaweiPods](https://github.com/Nshpiter/HuaweiPods)（关于页版式参考；本应用使用的 OS3 背景动效对应上游源文件标注 Apache-2.0）、[MobileGH](https://github.com/sheep-programmer/mobilegh)（LGPL-3.0，更新下载的镜像节点、并发测速与分段传输思路参考）、[hpu-lib-api](https://github.com/zhang-weiyu/hpu-lib-api) 与 [HPU_ReserveSeat](https://github.com/paidadadaxing98/HPU_ReserveSeat)（图书馆公开协议与前端资料参考）、拾光课程表（桌面小组件视觉参考）
- **内容服务**：[一言](https://hitokoto.cn)（首页短句来源，失败时使用内置句子）

以上项目与资料分别用于依赖或参考，不代表其作者或维护者为本项目背书。欢迎通过 Issue 反馈问题或提交 Pull Request 改进项目。

## 许可证

[MIT](LICENSE)
