本 Kotlin Multiplatform Android 客户端支持远程协议 v2：可以扫描 Desktop 的配对二维码，或手动输入电脑的局域网地址并核对 6 位验证码完成配对。连接先用局域网或 Cloudflare 中继完成发现、鉴权和 WebRTC 信令，随后把对话、状态、诊断、画面和输入全部切到 P2P；P2P 不可达或断开时自动退回局域网或中继并继续重试。

桌面侧的状态由 `domain/work/DesktopMirror`（对应 iPhone 端 `AstraviaKit` 的 `AppModel`）统一持有：配对记录（`domain/remote/pairing`）、唯一的桌面连接与断线重连（`domain/remote/link/DesktopLink`，对应 `ChannelManager`）、会话列表与聊天记录的离线缓存（`data/remote/SessionCache`，SQLite 存 JSON）。协议载荷解析、会话记录归并、按轮合并、筛选排序等纯逻辑按 `AstraviaKit` 逐文件移植，单元测试在 `commonTest` 中对应 iPhone 端用例；主机测试用 `commonTest` 里的 `FakeDesktop` 走真实的 v2 握手与加密。

## 用手机继续电脑上的工作

- 从会话的「更多」进入文件面板，切到「后台任务」，在命令下点「查看日志」。可按行搜索、刷新并复制原文。单次最多读取 4 MiB，超限时在电脑打开。[后台命令日志](../../../docs/adr/0235-mobile-command-logs.md)需要更新后的电脑端。
- 在电脑会话中展开工具步骤，点「查看完整输出」。可按行搜索，复制会保留完整原文。工具结果最多传输 524,288 个 UTF-16 代码单元，中文或转义较多的日志可能先达到消息字节上限。超限时保留预览，请在电脑上查看。
- 在电脑「设置 → 远程连接 → 已配对的手机」中为指定手机开启盾牌按钮。手机可以[处理待审批请求](../../../docs/adr/0225-mobile-approvals.md)，敏感内容仍回电脑处理。请勿在外部表单中填写密码或密钥。
- 两端登录同一账号，连接开启云端远程连接的电脑。在手机「设置 → 通知」打开「电脑任务通知」。需要支持推送的应用和服务端。点通知会重新核对电脑当前状态，详见[配置与限制](../../../docs/adr/0226-mobile-desktop-alerts.md)。
- 在电脑「设置 → 远程连接 → 已配对的手机」中，点目标手机旁的铅笔按钮，允许编辑会话目录中的本地文本文件。默认关闭，可随时撤回，和屏幕控制分开设置。手机打开文件预览后点编辑，保存时如遇版本冲突，先复制要保留的修改再重新加载。
- 支持已有的本地 UTF-8 文本，正文最多 128 KiB，转义字符较多时可能提前达到传输上限。隐藏文件、链接、SSH 和会话目录外的文件不支持编辑。
- 在电脑会话的 Git 面板点选变更文件，可分别查看已暂存和未暂存的修改。未跟踪文件按新增显示。二进制、过大文件和截断结果会有提示。详见[文件编辑和 Git 审阅](../../../docs/adr/0224-mobile-text-editing-and-git-review.md)。
- 在电脑设置的“已配对的手机”里，点这台设备的文件夹按钮，确认开启“管理本地项目与 Git”。在手机侧栏展开更多，进入[项目与 Git](../../../docs/adr/0231-mobile-project-management.md)。仅向可信手机授权。权限按设备单独开启，可以随时关闭。
  - 可在工作区下新建、打开一级文件夹，或让电脑选择其他目录。克隆使用无凭据的 HTTPS 仓库地址。选择目录、导入导出项目包、克隆和检出 GitHub PR 均需在电脑操作。项目包留在电脑，可能含隐藏文件和会话历史。重命名只改显示名，移除只取消登记，保留磁盘文件。
  - 打开本地 Git 项目，查看差异后可按文件暂存、取消暂存或提交全部可见的已暂存改动。电脑有未展示的暂存项时不能提交。切换分支前先清理改动。可按分支或 PR 编号创建工作树，在其中新建会话，将改动应用回干净的主目录，或在文件未被改动时撤销上次应用。已移除的工作树有快照时可恢复。遇到冲突或受限文件，请在电脑处理。
- 电脑端「设置 → 远程连接」为这台手机单独开启[文件管理](../../../docs/adr/0234-mobile-file-management.md)后，进入会话的「文件」。用「+」新建空文件或文件夹，通过行菜单重命名、选择目录移动或复制、确认移入电脑废纸篓。同名时不会覆盖。操作上限 512 项，复制最多 64 MiB。编辑文字需另开铅笔按钮。
- 在电脑会话或新会话的输入框上方点[目标模式](../../../docs/adr/0233-mobile-session-goals.md)，用纯文字启动多轮任务。可查看进度、用量和受阻原因，也可以暂停、恢复或清除。继续执行可能消耗更多 Token，清除活动目标会停止当前轮次并保留聊天记录。
- 电脑会话或选好项目的新会话里，点输入框的「+ → 引用项目文件」，按名称或路径查找本地文件和文件夹。最多选择六项，可和手机上传的附件一起发送或排队。引用电脑上的当前文件，切换项目时清空选择，文件移动或被替换后需重新选择。详见[引用说明](../../../docs/adr/0232-mobile-project-references.md)。
- 在侧栏点搜索，选择「电脑」或「全部」，输入会话正文中的关键词。在线且电脑支持时可搜索未加载的历史会话，点结果进入对应会话。每次最多返回 50 个电脑检索结果，可增加关键词缩小范围。离线或旧版电脑仍能筛选已加载的标题、摘要和项目名。
- 在电脑会话的更多菜单点[在会话中查找](../../../docs/adr/0241-mobile-session-timeline.md)，留空可浏览最近的问答。输入关键词后点「更早的结果」继续查找，点选一条会自动加载所需历史并高亮。点向下箭头回到最新消息，输入草稿保留。
- 在同一菜单点[导出 Markdown](../../../docs/adr/0242-mobile-session-export.md)，预览当前分支的完整问答正文，再点「分享文件」。附件、思考过程和工具详情不随文件导出。正文中的敏感内容仍会保留。传输快照超过 4 MiB 时请在电脑导出。
- 在电脑会话的更多菜单中打开[消息历史与分支](../../../docs/adr/0230-mobile-message-versions.md)，可编辑已保存的纯文字、切换版本或另开会话。原回复和输入框草稿会保留，切换会同步到电脑。带附件、引用或过长的消息请在电脑编辑。先处理当前回答、确认请求和追问队列。
- 在「消息历史与分支」点垃圾桶可[删除单条消息](../../../docs/adr/0240-mobile-message-deletion.md)。确认前可滚动核对全文或取消。删除会移除电脑上的这条纯文字用户消息及其标签，无法撤销。回复、后续消息、文件和输入框草稿保留。历史已变化或结果不明时，先刷新再核对。
- 电脑仍在回答时，可把追问加入队列。在队列里可移除消息，或把一条追问改为引导当前任务。队列暂停后可手动恢复。连接支持[队列编辑](../../../docs/adr/0229-mobile-queue-editing.md)的电脑后，还能上移、下移相邻追问，或把纯文字取回空白输入框。新版电脑还支持[取回原附件与上下文](../../../docs/adr/0236-mobile-queue-materials.md)。点输入框上方的组合可查看或整组移除。只带附件的消息会留空正文，补充要求或选好技能后再发送。原引用可用 30 分钟，电脑端重启后失效。未确认取回时请先核对队列。有待审计划或问题时，先完成确认。需要更新后的 MouliMouli Desktop，详见 [搜索与排队说明](../../../docs/adr/0223-mobile-session-search-and-queue.md)。
- 在会话列表底部加载更早的会话。在长对话中还可继续加载较早的消息。计划需要确认时，打开对应的会话即可查看并批准或提出修改意见。
- 编辑项目记忆前先确认项目。定时任务可以选择电脑上的项目、按手机时间设定单次执行，或按电脑时间每周执行一天或多天。自动化按电脑的无人值守策略运行，请核对任务说明和目标目录。连接新版电脑后，可编辑任务、查看运行记录和打开相关会话。编辑时默认保留原会话绑定，也可以主动更换。
- 新建电脑会话时，在位置旁点[选择专家](../../../docs/adr/0244-mobile-session-agents.md)。按名称、简介或账号查找专家，账号可带 `@`。选好后照常发送消息或启动目标。要取消选择，点专家名再选「不指定专家」。只显示电脑专家库中的档案。
- 在新建或编辑定时任务时点[任务模型](../../../docs/adr/0245-mobile-automation-models.md)，选择模型和该模型支持的思考强度。默认跟随电脑，每次运行时解析。指定模型不可用时该次执行失败，可手动切回「跟随电脑默认模型」。不改变聊天设置。
- 在「定时任务」中选择[每小时或每月](../../../docs/adr/0246-mobile-automation-calendar.md)。每小时可填 0 到 59 分，每月可多选日期和「最后一天」。没有所选日期的月份会跳过该日，月底重合只执行一次。每小时、每天、每周和每月计划都会按电脑时区预览下次运行时间。电脑未更新时只显示原有选项。
- 在「定时任务」的新建或编辑页，点[任务专家](../../../docs/adr/0247-mobile-automation-agents.md)，从电脑专家库中选择一位专家。选「不指定专家」即可清除。仅在任务新建会话时生效。复用已有会话时沿用它的专家设置。
- 新建任务时在「运行会话」选[新建专属会话](../../../docs/adr/0248-mobile-dedicated-automation.md)，核对项目与权限后确认。首次运行时才创建会话，保存后每次沿用它的上下文和专家。刷新任务列表后，可从卡片打开专属会话。
- 打开定时任务的[运行记录](../../../docs/adr/0249-mobile-automation-run-details.md)，查看耗时和连续错过时最后一次的时间。「有通知未送达」指部分或全部渠道投递失败，执行结果仍以记录状态为准。要看详细投递错误，请在电脑上查看。
- 在定时任务卡片点[打开最近一次会话](../../../docs/adr/0250-mobile-automation-latest-session.md)。电脑查找最近仍可打开的执行会话，自动跳过没有会话的记录。固定目标的任务只打开绑定会话。没有可用会话时仍可查看运行记录。
- [更换运行目标](../../../docs/adr/0251-mobile-automation-retarget.md)时，编辑已有任务，在「运行会话」选择每次新建、专属会话或已有会话，核对项目和权限再确认。原会话和执行记录保留。对已停用的任务，更换后仍需手动启用。
- 在任务指令下点「展开编辑」可输入长文本，点「预览 Markdown」可查看标题、列表和代码块。切换编辑和预览保留草稿，已选技能单独显示。点「取消」保留原稿，点「完成」把正文和技能一起带回表单。创建或保存后才会写入电脑。
- 新建或编辑定时任务时，选好项目后点「任务技能」。可按名称、别名或描述搜索已启用的[技能](../../../docs/adr/0137-mobile-skill-list.md)，再次选择可替换，点「移除技能」保留正文。更换项目后请重新选择或移除。手机只把指令开头的第一个 `@skill:` 引用单独显示，正文中的其他引用保留原样。
- 也可在任务指令开头输入 `/` 和关键词，横向滑动查看候选。短输入框和展开编辑器都支持。点技能后只替换开头的快捷指令，保留后面的正文。关闭建议或不选择时，斜杠仍是普通文字。
- 打开[定时任务或运行记录](../../../docs/adr/0252-mobile-automation-events.md)，新版电脑开始执行、保存结果或调整任务后，手机会自动更新。正在编辑的草稿和已加载的历史保留。刷新失败可重试，旧版电脑仍需手动刷新。
- 连接新版电脑后，任务列表按[创建时间](../../../docs/adr/0256-mobile-automation-creation-time.md)从新到旧排列。编辑、刷新或筛选不会把旧任务移到前面。创建时间相同时保留电脑返回的顺序，缺少创建时间的任务排在后面。项目页的前五项仍按运行状态、启用状态和上次运行时间选取。
- 在「定时任务」中按任务名称或指令搜索，也可以只看「已启用」「已暂停」或「已完成」。运行中的任务归在「已启用」。因项目移除或会话删除而暂停的任务会显示原因。执行过且已停用的单次任务归在「已完成」，具体结果见运行记录。
- 任务卡片会列出已开启的[前置检查与通知](../../../docs/adr/0253-mobile-automation-policy.md)。编辑或更换项目、会话时可再核对超时、Webhook 目标数和触发条件、Claw 通知。前置检查会在所选项目目录中运行。命令和通知设置请在电脑上修改。
- 在「定时任务」卡片查看上次和下次运行时间。手机显示当地时间和时区，还会按桌面端的取整规则显示距离下次运行的分钟、小时或天数，每分钟更新。计划预览仍按电脑时区。电脑未提供时间时不显示该项，暂停、挂起或到点后隐藏「下次运行」。
- 点「全部项目」后选择项目或普通对话，可以叠加关键词和状态筛选。项目按目录区分。新建任务会预选当前项目，编辑已有任务会保留原目标。已移除项目留下的暂停任务也能单独筛选。
- 连接新版电脑，选定项目或普通对话后点「[项目运行记录](../../../docs/adr/0254-mobile-automation-project-history.md)」。按时间查看该项目下各任务最近的 80 条运行记录，每页 20 条。任务移入前的记录也会显示。可打开对应会话，更早记录请从任务卡片进入「运行记录」。
- 在任务卡片点[立即运行](../../../docs/adr/0255-mobile-automation-run-and-cron.md)，核对任务名、项目和电脑访问权限后确认。等待期间不能重复提交。电脑受理后，结果请看运行记录。没有收到确认时，请先刷新并核对记录再决定是否重试。新版电脑会拒绝启动确认后被修改的任务。
- 在项目会话页点「定时任务」查看本项目的任务，新建时会预选当前项目。返回后保留会话筛选和位置。概况分别统计总数、已启用、运行中和上次未完成的任务，暂停的任务也可能正在手动运行。读取失败可在任务列表点「重试」。
- 项目页最多列出五项任务，运行中的排在前面，其次按是否启用、上次运行时间从近到远排列。点任务名查看完整指令和运行状态，点「查看全部」回到本项目的任务列表。任务被删除或移至其他项目后，详情页会提示，不会跳到同名任务。
- 新建任务默认打开「创建后启用计划」。想先核对指令和时间，关闭该选项，点「创建为已暂停」。之后可在「已暂停」中找到任务，确认后再打开卡片上的开关。暂停只阻止按计划执行，手动运行仍会以完全访问权限在电脑上执行。未收到暂停确认时，请先刷新并核对列表，再决定是否重试。
- 在新建页打开「推荐模板」，可预览每日晨间简报（工作日 09:00）、每日工作总结（每天 18:00）和每周复盘（周五 17:00）。时间按电脑时区计算。点「填入模板」只替换名称、指令正文和执行计划，保留项目、技能、运行会话、专家、模型和启用选择。可以继续修改，点创建后才会保存。
- 连接支持[自定义计划](../../../docs/adr/0255-mobile-automation-run-and-cron.md)的电脑，在「执行计划」选「自定义 Cron」。切换时会带入原日历计划。单次和固定间隔从空白开始，可点「从每天 09:00 开始」或直接输入五段表达式，例如 `0 9 * * 1-5` 表示按电脑当地时间周一至周五上午 9 点运行。
- 点分钟、小时、日期、月份或星期可多选，确认后只改这一段。清空选择等于「任意」，五段都选「任意」会每分钟运行。日期和星期都指定时，符合其中一项就会运行。含 `L` 等特殊写法的段落请直接编辑原文。新建或改动表达式后，核对电脑返回的下次运行时间和时区再保存。旧版电脑仍保留原有计划。
- 在电脑会话的更多菜单或会话列表的操作菜单点「基于此会话创建定时任务」。手机会填入会话标题并选好项目和会话，不会复制聊天草稿。填写任务指令、设置时间，核对执行权限和目标后确认创建。此入口需要电脑在线、支持绑定且该会话可复用。
- 「定时任务 → 新建定时任务」默认每次另开会话。要[复用已有会话](../../../docs/adr/0243-mobile-automation-binding.md)，先选执行项目或普通对话，再在「运行会话」里选择对应选项，按标题或摘要查找并选择。可加载更早的会话，换项目后需要重选。确认前核对目标与任务说明。运行会沿用上下文，以完全访问权限自动执行，会话忙时等待。创建后可从任务卡片打开绑定会话。
- 连接新版电脑后，在「定时任务」中点[中止本次](../../../docs/adr/0238-mobile-automation-abort.md)并确认。仅请求停止所选的这一次执行，已完成的操作不会撤销，后续计划保留。任务列表的「上次未完成」可能表示中止或失败，可打开运行记录查看实际结果。
- 在「批量任务」选取已登记的本地项目目录，设置并发数。默认使用沙盒，创建后需另行开始。选择完全访问前请确认允许任务修改沙盒以外的文件。
- 在「专家团」点「配置成员」，可以引用或复制专家、调整职责和转交队长。移除成员会删除团队专属指令和该成员的团队副本，专家库原档案保留。插件维护的团队只读。详见[手机任务管理](../../../docs/adr/0228-mobile-task-management.md)。
- 在电脑知识库列表或目录内点[整理记录](../../../docs/adr/0239-mobile-knowledge-records.md)，查看这台电脑各知识库最近的整理回复和失败原因。可切换上一条、下一条或返回最新记录。读取失败可重试，不会重新整理。关闭记录后回到原目录。
- 在「知识库」打开目录，点「多选」，每次最多选择同一目录的 50 项。点「仅清理 Wiki」只清除已生成的页面，保留电脑原资料。「删除原资料」会永久删除文件及所选文件夹的全部内容。确认前核对清单，失败后刷新，重新核对未完成项。整理中请等本轮结束。旧电脑不显示多选。详见[知识库批量整理](../../../docs/adr/0237-mobile-knowledge-batch.md)。
- 配合更新后的 MouliMouli Desktop，单个聊天文件或知识库文件最大 10 MiB。旧版电脑仍按 700 KiB 单帧限制处理，超过时请更新电脑端。中断后可重试。详见 [协议兼容说明](../../../docs/adr/0222-mobile-session-pages-and-chunked-uploads.md)。

云聊独立使用云端附件接口。Android 也支持从其他应用分享文件到云聊。可识别的 UTF-8 纯文本最多内联 120,000 字节。在新版云端，PDF、DOCX、XLSX、PPTX 仍会上传原件。每份 10 MiB 以内的文件最多提取 32,768 个 UTF-16 单元的文字，PDF 最多检查前 100 页。云聊把提取的文字和引用一起发送，可在消息卡片查看实际正文和截断提示。扫描件不做 OCR，表格只读取已存储的值。旧服务、其他二进制格式和过大的文件仅保留引用，需分析时请同时提供相关段落。未发送的附件草稿只保留在当前进程中。

This is a Kotlin Multiplatform project targeting Android.

* [/shared](./shared/src) is for code that will be shared across your Compose Multiplatform applications.
  It contains several subfolders:
  - [commonMain](./shared/src/commonMain/kotlin) is for code that’s common for all targets.
  - Other folders are for Kotlin code that will be compiled for only the platform indicated in the folder name.
    For example, [androidMain](./shared/src/androidMain/kotlin) holds the Android-specific `actual`
    implementations of the `expect` declarations in `commonMain`.

* [/androidApp](./androidApp/src) is the Android application entry point.

### Running the app

Use the run configurations provided by the run widget in your IDE's toolbar. You can also use this command:

- Android app: `./gradlew :androidApp:assembleDebug`

### Release APK

正式桌面发版时，GitHub CI 从同一提交自动构建固定密钥签名的 Android APK，
只提供 arm64-v8a 架构，并上传到对应 GitHub Release 的 `Astravia-arm64-v8a.apk`；
文件名不附桌面版本或 `android`。应用自己的版本独立维护在 `gradle.properties` 的
`astraviaAndroidVersionName` 与 `astraviaAndroidVersionCode` 中，不跟随桌面版本。签名配置与失败重跑见
[桌面发版说明](../../../docs/desktop/release-ci.md#同期-android-apk)。

本地 Release 构建需设置 `ASTRAVIA_ANDROID_KEYSTORE_PATH`、`ASTRAVIA_ANDROID_KEYSTORE_PASSWORD`、`ASTRAVIA_ANDROID_KEY_ALIAS`、
`ASTRAVIA_ANDROID_KEY_PASSWORD`，再运行 `./gradlew -PastraviaSplitApks=true :androidApp:assembleRelease`；缺少配置会明确失败。
Debug 构建与测试不需要这些凭据。

### Running tests

Use the run button in your IDE's editor gutter, or run tests using Gradle tasks:

- Android tests: `./gradlew :shared:testAndroidHostTest`
- Android emulator/device tests: `./gradlew :shared:connectedAndroidDeviceTest`

### Remote Desktop developer preview

Run the Cloudflare relay and Desktop locally, then scan the v2 pairing QR code shown in Desktop settings. The Remote Control page (from Home or Settings) renders the peer-to-peer desktop stream full screen; pointer, wheel, hardware keyboard, chat, status, and diagnostics use WebRTC DataChannels after bootstrap.

The network label follows the video transport's selected ICE pair. Native WebRTC interface/VPN metadata and the selected interface's real IP prefix distinguish LAN, internet, VPN, and TURN-relayed connections. Hidden addresses, missing interface evidence, and ambiguous routed private networks are explicitly shown as undetermined P2P connections. Interface addresses are used in memory only, never logged or persisted.

---

Learn more about [Kotlin Multiplatform](https://www.jetbrains.com/help/kotlin-multiplatform-dev/get-started.html)…
