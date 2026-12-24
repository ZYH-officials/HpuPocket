<div align="center">

<img src="docs/banner.png" alt="HpuPocket · 河理课表" width="100%">

[![Release](https://img.shields.io/github/v/release/ZYH-officials/HpuPocket?style=flat&label=release)](https://github.com/ZYH-officials/HpuPocket/releases)
[![License](https://img.shields.io/badge/license-MIT-blue?style=flat)](LICENSE)
[![Android](https://img.shields.io/badge/Android-12%2B-3ddc84?style=flat&logo=android&logoColor=white)](#构建)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.5-7f52ff?style=flat&logo=kotlin&logoColor=white)](#构建)
[![Compose](https://img.shields.io/badge/Jetpack%20Compose-Miuix-4285f4?style=flat&logo=jetpackcompose&logoColor=white)](#构建)

河南理工大学（HPU）学生的原生课表 App，个人开源项目。
把教务、实验平台、作业平台分散的网页系统，整理成一个可离线查看的 Android 应用。

</div>

> 非学校官方应用。课表、考试与成绩数据以教务系统为准。

> 本项目为 AI 开发项目：代码与文档主要由 AI 编写，人工负责需求、验证与发布。

## 下载安装

到 [Releases](https://github.com/ZYH-officials/HpuPocket/releases) 下载最新 APK，Android 12（API 31）及以上可直接安装：

| 包 | 说明 | 下载位置 |
|---|---|---|
| `HpuPocket-<版本>.apk` | 稳定版（main 分支），日常使用 | [正式发行版](https://github.com/ZYH-officials/HpuPocket/releases/latest) |
| `HpuPocket-<版本>-dev.apk` | 开发版（dev 分支），设置页多开发者选项 | 预发行版（Releases 页标 Pre-release） |

- 正式签名发行；从旧的 debug 签名包升级需**卸载重装**（会丢登录态与缓存），此后同签名可直接覆盖升级
- 小米 / 华为 / OPPO / vivo 等机型：装好后在设置页按提示开启**电池优化白名单**与**自启动**，否则上课提醒会被系统推迟

## 功能

| 模块 | 说明 |
|---|---|
| 课表 | 教务理论课 + 实验平台实验课自动合并（来源可选「教务 + 实验」或「仅教务」），含教室、教师、周次；可切换查看其它学期的教务课表；当前周带当前时间虚线；缓存离线秒开 |
| 首页 | 正在上课 / 下节课状态、提醒中心（作业、考试、公告，无提醒时显示闲话）、快捷入口、宿舍电量与一言（来源可选） |
| 首次导引 | 分页导引里选入学年级、称呼、主题与课表来源；学期列表只保留入学后的学期，设置页可改称呼与一言来源 |
| 考试 / 成绩 | 考试安排与倒计时、成绩查询 |
| 空闲教室 | 按日期、楼栋查询空闲教室：全天空闲徽章、当前节高亮、空闲节次统计 |
| 图书馆 | 只读查询空闲座位与座位图（靠窗 / 电源 / 电脑筛选）、当前预约、历史与违约记录；复用统一认证登录，不支持预约 |
| 宿舍电量 | 微后勤扫码登录，查看房间余额与近 14 天用电记录（只查询，不充值） |
| 作业 | 作业平台待提交汇总（第三方服务，账号单独填写） |
| 提醒 | 上课提醒（精确闹钟 + 每日自愈重排）、每周课表概览 |
| 桌面小组件 | 最小 2×2、横竖可调，今日课程可滚动，附明日预告 |
| 公告 | 首页喇叭入口，支持历史公告与未读标记 |
| 更新 | 手动检查 GitHub Releases；应用内下载安装包（14 节点并发测速、8 路分段并行、自定义镜像、断点续传、SHA-256 与签名校验） |
| 会话 | 会话过期自动重登；退出登录清会话与缓存 |
| 诊断 | 一键导出日志（不含密码与原始响应），方便反馈问题 |

## 分支

| 分支 | 说明 |
|---|---|
| `main` | 稳定版，面向日常使用，不含开发者选项 |
| `dev` | 开发版，设置页含开发者选项（测试通知、模拟会话过期等） |

## 构建

- Android Studio（或 JDK 17+）打开本目录，`./gradlew assembleRelease`
- minSdk 31，targetSdk 37；UI 为 Jetpack Compose + Miuix 0.9.5（HyperOS 风格）
- 仓库不含签名密钥：根目录放一份 `keystore.properties`（storeFile/storePassword/keyAlias/keyPassword，已 gitignore）即用正式签名；没有则自动退回 debug 签名，克隆即可编译
- 正式签名与 debug 签名互不兼容，更换签名需卸载重装

## 项目结构

```
app/src/main/java/com/hpu/timetable/
├── data/       教务(jw)、实验(lab)、作业(hw)、微后勤(whq)协议与缓存，会话自动重登(auth)
├── notify/     精确闹钟提醒、每日自愈重排、开机恢复
├── widget/     桌面课程小组件（RemoteViews）
├── ui/         Compose 界面：课表 / 今日 / 考试 / 成绩 / 教室 / 电量 / 作业 / 公告 / 设置 / 关于
├── MainActivity.kt
└── TimetableApp.kt   日志与崩溃记录
```

## 隐私

- 学号密码经 Android Keystore 加密后只存本机，可在登录页关闭记住密码
- 宿舍电量通过微后勤扫码登录，只在本机保存会话，仅查询余额与用电记录
- 图书馆座位系统复用统一认证会话只读查询，不保存图书馆密码，不提供预约
- 课表、成绩等缓存只存本机，没有自建服务器，不上传任何数据
- 公告从公开仓库读取，仅下载公告内容，不上传本机数据
- 退出登录清会话与缓存，卸载即全清
- 只读查询，不代替用户提交任何操作
- 「导出日志」由用户主动触发，日志不含密码与原始响应

## 致谢

- 协议与架构思路参考 [ZZUPocket](https://github.com/3beuml/ZZUPocket)（MIT）
- 界面组件来自 [Miuix](https://github.com/compose-miuix-ui/miuix)（Apache-2.0）
- 关于页版式与背景动效参考 [HuaweiPods](https://github.com/Nshpiter/HuaweiPods)（Apache-2.0）
- 一言短句来自 [一言](https://hitokoto.cn)

## 许可证

[MIT](LICENSE)
