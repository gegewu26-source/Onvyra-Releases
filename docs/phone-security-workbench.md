
# 手机渗透与逆向工作台：本次交付与下一步

## 本次实际加入

从用户提供的 Pentest-Skills-Merged.rar 中审阅并提炼16份来源，合并为4个任务技能、11篇按需参考。原来44个内置技能保留，更新后共48个。新增内容只含Markdown，约38KB；没有增加界面入口，没有执行原包脚本，也没有安装新的Android应用或改变Root权限策略。

| 原有扩展管理中的技能名 | 用途 |
| --- | --- |
| phone-security-workbench | 检查真实工具与运行环境、选择流程、保存任务及恢复进度 |
| phone-web-api-testing | 接口/SPA/Schema、双身份授权、Session/JWT、CORS/CSRF、输入和错误处理 |
| phone-android-reverse-workflow | APK完整性、Manifest/DEX/ELF、调用链、动态观察与补丁回归 |
| phone-security-evidence | 误报复核、任务证据、脱敏、复现与报告 |

在原有扩展管理中选择需要的入口即可。新技能不默认改变用户已有助手和聊天中的技能勾选；初次使用可选择工作台和当前题型条目。运行时先加载短入口，再按需读参考文件，避免把236份材料全部注入聊天。用户自建技能与内置同名时，仍优先保留用户版本。

本次还修复 android-pentest 文档对不存在的 client-reverse 技能的引用，改为已有 android-reverse-engineering。应用的模型、模式、翻译、绘画、图标和保活设置均不是本次修改对象。

## 包中做过哪些修正

- HTTP 400、200和响应头变化不能直接证明认证绕过或业务影响。
- CORS/CSRF必须区分HTTP客户端伪造请求头与浏览器真实跨站行为；当前浏览器工具限制导致无法验证时明确记为未验证。
- JWT缺jti并不自动意味着无法撤销，少量会话样本不能证明达到特定熵强度。
- 写入型IDOR不必依赖CSRF或受害者会话，必须用测试身份与对象归属对照判断。
- 去掉原包默认删除用户、批量提取、向第三方回连外发数据、固定严重等级和强制Tor的做法。
- 不把原包中的第三方站点、桌面安装指令、全局提示覆盖或自动化脚本原样交给手机执行。

协议与方法核对：[OWASP WSTG](https://owasp.org/www-project-web-security-testing-guide/)、[OWASP API授权](https://owasp.org/API-Security/editions/2023/en/0xa1-broken-object-level-authorization/)、[MDN CORS](https://developer.mozilla.org/en-US/docs/Web/HTTP/Guides/CORS)、[JWT RFC7519](https://www.rfc-editor.org/rfc/rfc7519.html)、[OWASP MASTG](https://mas.owasp.org/MASTG/)。

## 现有环境怎样组合

建议按三层整理，复用已装组件：

1. **Android/Termux原生层**：Frida核心17.2.14、frida-tools14.10.4；默认Android frida-server同为17.2.14，另有17.9.6备用文件；原生lldb-server21.0.0。默认客户端/服务端版本匹配，不能再按“Kali没有”判断整台手机缺Frida。只验证了路径、版本与arm64架构；没有对任何用户应用附加、Hook或dump，也没有证明服务当前在线。
2. **Kali层**：沿用现有PhoneTools的Web/API、浏览器、内网、抓包、SecLists和编译运行环境。普通HTTP/TCP、Host/SNI和分批扫描、报告已可调用。Android Bionic程序与Kali glibc程序分开使用。
3. **APK工具层**：已有qingf应用中的JADX/资源/构建签名工具目录。通过实际MCP目录调用其能力，并对用户样本做完整验证，不在Kali重复安装整套APK工具。

这些版本是2026-10-21的盘点快照，后续由工作台先检查当前状态。用户说已开放的Root执行权限按现有状态保留，本次没有增加、重写或验证那个入口；新Skill提供方法，不构成执行引擎或软件安装器。

## 最值得继续补齐的能力

| 优先级 | 事项 | 完成标准 |
| --- | --- | --- |
| 高 | 两个MCP按任务导入/导出文件与结果 | 同一APK/PCAP/报告能在两侧读取，大小和SHA-256一致；不开放整个私有目录 |
| 高 | Frida/LLDB实际工作链 | 自有样例进程连接、附加、最小观察、触发命中、退出，逐阶段有证据 |
| 高 | 已有mitmproxy的任务入口 | 测试站点捕获→查看→单次重放→保存结果；证书与代理仅用于明确测试上下文 |
| 中 | 字典与长任务覆盖量 | 输入量、实际发送量、已完成偏移、超时和恢复状态均可追溯 |
| 中 | 出口与持续运行 | IPv4/IPv6、浏览器与工具、Root原始发包、代理断开、真实重启和长锁屏分别验证 |
| 按赛题 | 离线CTF和Linux ELF工具 | 确认缺少时再加John、GDB/LLDB客户端、ELF/Python分析库等，以样例验收 |
| 可选 | Hashcat/GPU | 先枚举OpenCL设备与短基准；有libOpenCL文件不等于Kali能使用Android GPU |

不建议用“安装整个Kali工具集合”作为完工标准。手机上需要的是可重复的工作链与证据，兼容性仍取决于架构、Android内核、驱动、样本加固和比赛题型。

本次没有新装Frida、Hydra、Hashcat、John、GDB或Ncat/Socat，没有改系统证书、SELinux、全局路由、节点或Root管理器，也没有对外部服务器执行扫描。

## 来源与许可证

归档共236份SKILL。选入来源、原始SHA-256、适配内容和被排除的220份名称记录在源码 assets/builtin_skills/catalog.json 的 additionalLibraries。选用来源中10份在frontmatter声明MIT，6份未声明；归档没有完整LICENSE/COPYING/NOTICE，因此没有把它们统一标成XuanXing的许可证。原归档未修改。

本次是中文提炼与纠错版，未把原236份文档、脚本和第三方目标全量打入软件。来源说明见 assets/builtin_skills/NOTICE-Pentest-Skills.md。

## 本次验收结果

- 从上述原项目目录构建，11项技能相关JVM检查通过。
- 手机同源码debug构建上的实际工具验收通过：48个技能正文经use_skill读取，所有catalog中的文本资产逐字提取校验通过；测试使用隔离缓存目录，未改用户技能与勾选设置。
- debugAndroidTest不能跨变体直接验证经过R8裁剪的optimized运行库；最初测试runner初始化失败没有计为通过。完成匹配变体验收后，已覆盖恢复optimized并正常启动。
- 最终安装包为非调试优化版，原包名和签名保留，手机安装APK与outputs交付APK的SHA-256一致：86a1e97de2a751369acf021ad5cdd4942a7ca66606275a1325cdd70a6a5a0528。
- 最终应用目录实际有48项内置技能，新增15个文件的SHA-256全部与打包源文件一致。覆盖安装前后、首次启动前的偏好和聊天数据库字节相同；验收前后用户技能文件相同。临时测试应用已移除，没有新增常驻应用。
- 以上验证的是技能提取、工具读取和最终安装状态，没有调用用户模型，也没有把扫描、附加、Hook、抓包重放或所有逆向任务宣传为已经完成。

历史验收记录保留在 outputs 文件夹；当前版本以本次验收记录为准。
