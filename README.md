# TGAM BLE Receiver

原生 Java Android 接收端。通过 BLE 连接 `TGAM_DUAL`，实时显示 TGAM RAW 波形和指标，并可让 dongle 扫描、连接和断开下游 NUS 设备。

## 连接设备

1. 在支持 BLE 的 Android 6.0 或更新版本上安装 `TGAM-Receiver.apk`。
2. 授予蓝牙权限。Android 6–11 需要授予定位权限并开启系统定位。
3. 点击「手机扫描 dongle」，选择广播中的 `TGAM_DUAL`。App 请求 MTU 247 并订阅 NUS TX 通知。接收完整 RAW 帧需要至少 77 的 ATT MTU。
4. 如果 dongle 固件支持控制特征值，可在 App 内扫描和连接下游 NUS 设备，或从连接槽位断开它们。手机连接占用 dongle 的一个 BLE 槽位。App 退到后台时会断开手机连接。

App 显示最近 1024 个原始采样点、信号质量、注意力、放松度、八频段功率，以及有效帧、异常帧、RAW 缺失点和乱序/重启计数。RAW 波形使用原始计数并自动缩放。指标帧中缺少的字段保留上一次的值。

## Windows 构建

安装 Python 3、JDK 17、Android SDK Platform 35 和 Android SDK Build Tools 35.0.0。将 `JAVA_HOME` 指向 JDK，随后在仓库根目录运行：

```powershell
python build.py --sdk C:\path\to\Android\Sdk
```

也可以设置 `ANDROID_HOME` 后直接运行 `python build.py`。脚本使用 Android SDK 工具生成并校验 `TGAM-Receiver.apk`，首次构建时会在本机生成开发签名密钥 `debug.keystore`。在同一台开发机上保留该文件，可以继续用同一签名覆盖安装。

## 运行协议测试

```powershell
New-Item -ItemType Directory -Force -Path build\test-classes | Out-Null
javac -encoding UTF-8 -d build\test-classes src\com\tgam\receiver\Protocol.java src\com\tgam\receiver\ControlProtocol.java tests\ProtocolTest.java tests\ControlProtocolTest.java
java -cp build\test-classes ProtocolTest
java -cp build\test-classes ControlProtocolTest
```

## BLE 数据协议

- NUS 服务 UUID 为 `6e400001-b5a3-f393-e0a9-e50e24dcca9e`，TX 通知特征值为 `6e400003-b5a3-f393-e0a9-e50e24dcca9e`。
- 每条通知包含一帧 `A5 5A TYPE LENGTH PAYLOAD CRC_H CRC_L`。
- `0x01` 的载荷包含 32 位首样本序号和 32 个有符号 16 位大端 RAW 点，整帧共 74 字节。
- `0x02` 的载荷转发 TGAM 指标字段 `02`、`04`、`05` 和 `83`，允许缺项。完整指标帧为 38 字节。
- CRC-16/CCITT-FALSE 覆盖 `TYPE` 到载荷末尾，初值 `FFFF`，多项式 `1021`，高字节先发。RAW 序号按 32 位回绕，App 每次连接时重新建立期望序号。

## 下游设备控制

控制服务 UUID 为 `6e400010-b5a3-f393-e0a9-e50e24dcca9e`。控制特征值 `6e400011-b5a3-f393-e0a9-e50e24dcca9e` 支持 Write Request 和 Notify。先订阅通知，再以 ASCII 写入带 CRLF 的单条指令，总长最多 20 字节。

App 使用 `AT+CONMODE=1`、`AT+ROLE=2`、`AT+SCAN`、`AT+CONN=<扫描序号>`、`AT+DISC=<槽位>` 和 `AT+LINKS` 管理下游设备。扫描结束后按当次扫描序号连接，断开时使用连接槽位。回复和异步连接事件使用 CRLF 分行，App 会重组跨通知的回复。手机操作期间，建议避免在 USB AT 口同时执行下游扫描和连接指令。
