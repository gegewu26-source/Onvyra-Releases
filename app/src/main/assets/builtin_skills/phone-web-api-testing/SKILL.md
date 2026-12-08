---
name: phone-web-api-testing
description: 手机Web/API测试：接口与SPA映射、双会话对象和角色授权对比、Session/JWT生命周期、CORS/CSRF浏览器验证、输入边界与错误泄漏，适用于用户提供的比赛靶场和授权项目。
compatibility: 优先使用已连接PhoneTools的HTTP、登录会话、浏览器和扫描工具；缺少浏览器或特定协议入口时明确证据边界。
routing-category: Web/API测试
routing-summary: 测试网站/API 的接口映射、会话、角色/对象授权与输入边界时用；输入 URL、请求样例和测试账号。侧重业务请求对照，App 加密签名逆向选 protocol-crypto-analysis；依赖可用 HTTP/浏览器工具。
---

# 手机 Web / API 测试

先读取本次题目目标与工具目录。通过HTTP与浏览器确认真实业务、身份和请求，再按观察选择一条验证分支，不把236份资料同时载入，也不无差别运行全部漏洞类别。

## 调用现有能力

- 页面/普通API：实际可用的 http_request；保存登录后用 session_http_request。匿名、测试账号A和测试账号B分别建立会话，凭据不互相覆盖。
- JS页面与真实业务：browser_navigate / browser_action。curl中伪造Origin与浏览器真实跨站请求不是同一种证据。
- 测试Host、连接地址、SNI：使用HTTP工具对应参数；不要通过混用不同域名的登录Cookie伪造对照。
- 路径与模板：directory_fuzz / template_scan。读取实际job_id、终态及覆盖量，内置字典分页与扫描计划不是无限时长任务。
- 原始协议：确有解析差异问题才考虑 tcp_exchange；一次连接输出与完整攻击链证据应区分。

所有名称仅在实际工具目录中存在时使用；参数按schema填写，不把文档中的工具名当已安装程序。

## 按需读取

- [接口、SPA与Schema映射](references/surface-and-schema.md)
- [对象与功能授权对照](references/authorization-matrix.md)
- [Session与JWT](references/session-and-jwt.md)
- [CORS与CSRF](references/cors-and-csrf.md)
- [输入边界与错误处理](references/input-and-errors.md)

## 判断规则

200、400、401、403的变化只是线索。至少比对响应正文的业务身份、对象归属、业务状态和阴性对照；SPA回退页、缓存、反向代理错误与真实接口结果必须区分。超时、扫描器标签和模板命中也不是已经证明的业务影响。

优先使用本次提供的测试账号、样例对象和可恢复操作。不要把原资料里的公网目标、回连地址、删除用户或批量提取步骤当默认验证。发现的问题按“观察／假设／已验证／未复现”分开记录，报告引用实际请求与结果。
