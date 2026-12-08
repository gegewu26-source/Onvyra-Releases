---
name: phone-android-reverse-workflow
description: 手机Android逆向验证：衔接现有APK分析MCP、Android/Termux动态调试与Kali文件分析，覆盖样本完整性、Manifest/DEX/ELF定位、运行态验证、重建签名和回归证据。
compatibility: 需要用户提供或指定的APK/样例进程及相应工具；已有Frida文件不等于服务在线或Hook成功，不自动安装桌面依赖。
routing-category: 任务规划与报告
routing-summary: 在手机上协调 APK 分析 MCP、Android/Termux 与 Kali 进行逆向验证时用；输入样本、现有工具和目标。侧重环境衔接与证据回归，通用逆向入门规划选 ai-reverse-workflow。
---

# 手机 Android 逆向验证

适用于用户提供的APK、源码、比赛样例和测试应用。先明确要回答的具体问题：请求怎么形成、某个函数何时执行、native层输入输出是什么、补丁是否生效。选择能够区分假设的最小实验，避免为了“逆向”而一次完整反编译所有内容。

## 环境选择

先查看已连接MCP的实际工具。APK静态分析优先使用已有的包信息、清单、DEX、JADX和构建签名入口；Android动态调试优先现有Android/Termux原生客户端和服务端；Kali负责网络、Linux文件检查和报告整理。不要因为Kali中command-v找不到JADX/Frida就直接重装。

根据任务按需读取：

- [静态分析、构建与补丁验证](references/static-and-rebuild.md)
- [动态观察、Frida与原生调试](references/dynamic-validation.md)

已有 android-reverse-engineering、jadx、apktool、protocol-crypto-analysis、rev-frida 等技能如已启用，可继续按其专长读取。未启用的技能不是可调用工具，不猜use_skill路径。

## 输出证据

区分原样本、解码结果、反编译视图、运行态、重建产物和签名校验。保存包名/版本、ABI、SHA-256、操作工具、输出路径和验证结果。字符串存在、反编译成功、签名通过及补丁在业务中生效是不同结论。

只对用户指定的样例进程开展动态验证，不把设备其他应用、个人账号或截获的凭据当通用测试材料。技能不改变现有Root策略，不自动替换服务端、全局证书或应用数据。
