# ADR-0226 已配对手机的电脑任务通知

## 状态

已接受。依赖 [已配对设备的单次审批](0225-mobile-approvals.md) 与同账号的客户端网关。现有推送登记表继续使用，无数据库迁移。

## 背景

手机离开前台后可能暂停网络。长连接和定时唤醒都不能保证及时收到待处理请求。持续运行完整会话镜像还会占用电脑资源。

## 决策

- 默认关闭。电脑启用云端连接并支持推送时，在该手机专属的 `device.status` 返回 `pushRoute` 和 `pushEnabled`。地址由配对标识加用途前缀计算，重新配对会换地址。旧版客户端忽略新字段，未收到地址的手机不发起新配置。
- 手机经已登录的 `POST /api/v1/push-tokens` 登记本机推送令牌。服务器返回 `delivery_enabled`。开启时手机向已连接电脑发送 `push.configure`，只传开关、平台与显示语言。电脑通过 `GET /api/v1/push-tokens/:route/:platform` 确认同账号下存在登记且平台可投递，复核配对后保存配置。关闭或退出时手机按地址和平台删除登记。撤销配对或关闭电脑云端连接会停止发送。
- 电脑直接订阅运行状态、用户提问、计划与授权队列。主动中止、请求关闭都不提醒。仅获[审批授权](0225-mobile-approvals.md)的设备接收审批提醒。Android 已连线时由本地会话通知负责，iOS 前台不展示系统横幅。
- `POST /api/v1/remote-alerts` 接受受限事件类型和不透明会话标识，按账号、地址和平台查找单个目标。没有上传问题、计划、路径、输出、审批参数或可操作链接。服务器根据事件生成固定文字，投递有效期 15 分钟。服务商报告令牌失效时按原记录和版本移除，避免收到旧回执时丢失新令牌。
- 点击提醒需匹配本机登记与当前电脑。会话重新打开最新状态，审批回到实时待办。通知本身不具备任何审批权。授权规则参考 [OWASP ASVS 5.0.0 V8.2.1 至 V8.2.3、V8.3.1 至 V8.3.2](https://github.com/OWASP/ASVS/blob/v5.0.0/5.0/en/0x17-V8-Authorization.md) 和 [Authorization Cheat Sheet](https://cheatsheetseries.owasp.org/cheatsheets/Authorization_Cheat_Sheet.html)。

[云端定时任务通知](0269-cloud-schedule-push.md)共用以下供应商配置，独立登记和移除，无需配对电脑。

## 启用与运维

- iOS 在个人签名配置设置 `MOULI_APNS_ENVIRONMENT` 为 `development` 或 `production`，对应应用标识和签名描述文件须启用推送。服务端设置 `CLIENT_V1_APNS_KEY_FILE`、`CLIENT_V1_APNS_KEY_ID`、`CLIENT_V1_APNS_TEAM_ID`、`CLIENT_V1_APNS_BUNDLE_ID`。测试环境另设置 `CLIENT_V1_APNS_SANDBOX=true`。发送使用 [APNs HTTP 接口](https://developer.apple.com/documentation/usernotifications/sending-notification-requests-to-apns)。
- Android 仅在 Gradle 属性 `mouliFirebaseAppId`、`mouliFirebaseApiKey`、`mouliFirebaseSenderId`、`mouliFirebaseProjectId` 齐全时编入 Firebase Messaging。使用对应应用的公开配置。服务端设置 `CLIENT_V1_FCM_SERVICE_ACCOUNT_FILE`。数据消息交由[手机端接收服务](https://firebase.google.com/docs/cloud-messaging/android/receive)应用通知偏好。
- 两种私钥文件都只放在后端，使用只读挂载和最小授权。更新文件或环境变量后重新启动后端进程。手机端不保存服务账号材料。移动端若缺少供应商配置，继续使用原有本地通知。

## 备选方案和影响

持续保持后台连接增加用电，iOS 仍可能挂起。推送只提供事件通知，不承诺送达或顺序。服务商可以看到通知类型和不透明标识。网络中断期间关停推送可能无法立即清理登记，重新连接后可重试。Android 的项目静音依赖本地会话缓存，开启项目静音且未知所属项目时跳过该会话的远程提醒。要求完全离线的用户可保持关闭。
