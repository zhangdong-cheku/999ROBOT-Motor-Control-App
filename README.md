# 999ROBOT-Motor-Control-App · 小墨测试（999ROBOT 电机板控制 APP）

[![999ROBOT Hub](https://img.shields.io/badge/999ROBOT-Project%20Hub-2563eb.svg)](https://github.com/zhangdong-cheku/999ROBOT)
[![Platform](https://img.shields.io/badge/Platform-Android%208.0%2B%20(BLE)-0f766e.svg)](#独立构建--standalone-build)
[![License: MITNC-1.0](https://img.shields.io/badge/License-MITNC--1.0-red.svg)](./LICENSE)

**999ROBOT Motor Control App** (`com.robot999.xiaomotest`) is a standalone, zero-network Android Bluetooth Low Energy (BLE) controller and dual-channel current oscilloscope built for **999ROBOT** ESP32 dual-channel differential-drive motor boards (protocol `1.1.6-ble.4-d802`). It runs completely offline (`INTERNET` permission is strictly excluded at build time) and integrates BLE Nordic UART link management, lease-guarded drive control, emergency stop & fault recovery, and 100 ms dual-wheel (`M1` / `M2`) current/peak/voltage/ripple waveform diagnostics on a single screen.

本工程是 **999ROBOT** 生态下的 **电机板蓝牙控制与双路电流波形诊断 Android APP**（应用名：**小墨测试**，包名：`com.robot999.xiaomotest`，可与原小墨 APP 并存）。面向 999ROBOT ESP32 双路驱动底盘（左轮接 `M1`、右轮接 `M2`，协议目标 `1.1.6-ble.4-d802`），单屏集成蓝牙直连、300 ms 租约保护底盘遥控、急停锁定恢复与双路传感器实时示波曲线，无需登录、无需联网（构建期强制校验零网络权限）、无需部署任何服务器。

---

## 核心特性 / Key Features

- **纯离线安全 BLE 直控（Offline BLE NUS Control）**：基于原生 Android BLE（Nordic UART Service 带响应写入 + MTU 动态分片重组），`robot.drive` 指令采用 `300 ms` 租约与 `~95 ms` 心跳续租，松手、切后台、断线或触控取消即刻停车。
- **双通道实时传感器示波（Dual-Channel Telemetry Scope）**：12 秒滚动示波器实时绘制左右轮 `M1` / `M2` 的 **采样电流（A）**、**窗口峰值（A）**、**传感器 ADC 电压（mV）** 与 **电流纹波（A）**，支持过流/堵转保护触发快照一键「回看」。
- **安全急停与上电自检恢复（E-Stop & Guided Fault Recovery）**：支持首次车轮悬空左右轮映射确认、急停闭锁、4 秒冷却/静止/零漂校验解锁流程，不含任何绕过板端硬件保护的裸驱指令。
- **零 Gradle 依赖极速构建（Zero-Gradle Reproducible Build）**：仅需本地 JDK 17、Android SDK 与 Python 标准库即可先跑纯 Java 协议单测再一键编译签名生成 APK。

---

## 手机使用

1. 安装 `dist/XiaomoTest-1.2.0.apk`。打开「小墨测试」，点「连接」。Android 12 及以上使用附近设备权限，Android 8–11 扫描需要系统定位权限。
2. 选择自己的 `999ROBOT-Motor-XXXX`。单板只接一台客户端，请先断开其他应用的连接。新版 D802 测试固件配对码为 `0000`，要求六位时输入 `000000`。已有配对可直接重连。旧固件仍使用原配对码。全零密码容易被猜到，仅适合受控测试环境。
3. 如新板无左右轮映射，请先将车轮架空。点「确认左右轮方向」，检查左 M1、右 M2 和接线极性，确认后才会保存到电机板。若方向需要调整，锁定急停后点「左右轮方向」。有正确映射的板可直接使用。
4. 确认周围安全后点一次「恢复遥控」，等待显示「可遥控」。按住前进、后退、左转或右转，松开或滑出即发送停车指令。中央「停车」撤销当前运动，底部「急停并锁定」会立刻锁定，需再次点「恢复遥控」。直驱固件按正反方向输出，不提供比例调速。
5. 初次测试应保持车轮离地，分别短按检查前后和左右。发现方向错误请先急停、核对接线和方向。无线控制不能替代硬件急停。

## 看懂传感器曲线

蓝色实线是左轮 M1，橙色虚线是右轮 M2。主屏滚动显示最近 12 秒，以手机收到数据的时间为准，默认约每 100 ms 更新一次。切换曲线不发运动命令。

| 视图 | 读数与单位 | 用途 |
| --- | --- | --- |
| 电流 | 带正负号的采样电流，A | 检查双轮负载。正负与接线和检测方向有关。 |
| 峰值 | 两次上报之间各路电流窗口平均值的最大绝对值，A | 看起步和转向冲击。两路峰值可能发生在不同时刻。 |
| 电压 | 电流传感器送到 ADC 的电压，mV | 检查零点和供电波动。该值不能当作电池电压。 |
| 纹波 | 板端采样窗口内电流峰峰值，A | 对照起动和稳态下的电流波动。 |

红色虚线表示单路持续过流门限，纵轴会随读数缩放。越过虚线不代表已脱扣，是否保护以板端实际状态为准。旧固件缺少峰值或限值时显示为空。采样无效时不画该路电流，仍保留可用电压。长时间没有新数据时，曲线淡化，数字显示为横线。

发生过流、堵转、采样异常等情况后，点击曲线下方的「回看」查看本次运行中最近一次记录，红线标出事件接收时刻。受上报周期影响，曲线可能不含最后的短促峰值，此时以保护消息里的触发读数为准。点「返回实时」继续看最新值。记录保留在内存中，退出应用后可能清空。查看记录和切换曲线都不会停车或解锁，请先停车再仔细查看。

## 锁定或隔离后恢复

- 先排除堵转、过载和供电异常。点「恢复遥控」后，APP 会先发送停车指令并等待确认，在最多 4 秒内检查冷却、双路传感器、车轮静止和左右轮映射。车板确认解锁并回报两路正常后，方向键才会生效。不会续跑之前的方向指令。
- 检查期间可点「取消恢复并锁定」或中间的「停车」。超时或中途断开后需重新点击。若首次使用尚未配置左右轮，请按界面确认方向。
- 出现「电流零点漂移」时，请检查传感器供电、地线和接线。排除故障后，保持小车静止，在正常使用的供电状态下重启车板，待初始化完成再连接。若仍漂移，保持锁定并检修，切勿带载调零。

## 通信与保护

- 仅在初次建链阶段遇到 Android 133 错误时最多重试三次，总连接时限仍为 10 秒。取消或退到后台会终止建链。已经进入服务发现或遥控阶段后掉线，必须手动重连并恢复。
- 原生 Android BLE，使用 Nordic UART Service 和带响应写入，订阅 TX 后读取状态。按协商后的 MTU 分片并按换行符重组回包。
- 只有在板端确认状态正常、双通道有效且解锁回执与新状态一致后才能行驶。方向命令使用 `robot.drive`，租约 300 ms，前一条确认后约每 95 ms 更新一次。停发后由固件执行租约保护，实际车轮停稳时间还受惯性和负载影响。
- 延迟、断线、切后台或触控取消时撤销按压状态。断线后需重新连接和启用。切勿在通信失效时依赖手机作为唯一制动手段。
- 首次设置轮向仅在手动确认、锁定、空闲状态下使用固件的一级维护协议。保存后关闭会话并重新读取映射，不会自动解锁。应用没有原始电机直驱或绕过保护的命令。

## 独立构建 / Standalone Build

在 Windows 安装 Python 3.10+、JDK 17、Android SDK Platform 36 与 Build Tools 35.0.0。设置 `JAVA_HOME`、`ANDROID_HOME` 可指定工具链目录。构建不依赖原小墨项目、固件源码或其他业务目录。

双击 `build.cmd` 或执行：

```powershell
python -B build.py
```

脚本会先执行纯 Java 协议测试（`tests/DriveTest.java`），再使用本地 SDK、JDK 和 Python 标准库打包、对齐、签名并校验，最终生成 `dist/XiaomoTest-1.2.0.apk`。开发签名保存在本地 `.local/` 目录（已由 `.gitignore` 排除，不进入代码仓库）。

## 代码结构 / Repository Layout

- `app/src/main/java/com/robot999/xiaomotest/MainActivity.java` — 单屏遥控器、蓝牙选车窗口、触控与生命周期管理
- `app/src/main/java/com/robot999/xiaomotest/CarLink.java` — BLE 扫描、配对、GATT NUS 分片收发与状态机校验
- `app/src/main/java/com/robot999/xiaomotest/Drive.java` — 按住行驶、停车、急停闭锁、回执与租约超时状态机
- `app/src/main/java/com/robot999/xiaomotest/ScopeData.java` & `SensorPanel.java` — 双路传感器波形缓存、事件前快照与四视图绘制
- `tests/DriveTest.java` — 无需实车连接的驱动协议与安全状态机离线回归测试

## License

Released under the [MIT + NO CLAUDE License (MITNC-1.0)](./LICENSE).
