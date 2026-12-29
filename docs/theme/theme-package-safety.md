# 主题包安装与信任安全规范（当前 v13）

> 当前 Android 本地测试候选：主题包协议1、Home UI Contract 1、Renderer 2、DTCG-2025.10；正式新版尚未发布。本文件描述当前实际实现的安全边界，不再沿用早期“所有签名失败一律拒绝”的旧规则。主题是受限声明式资源数据，不是可执行 Android 插件。

## 1. 信任来源和安全校验是两件事

| 实际来源状态 | 判定 | 安装规则 |
|---|---|---|
| 已验证官方 | APK 内置 official-1 公钥通过 ECDSA P-256 / SHA256withECDSA 原始清单验签 | 通过全部硬校验后，正常确认安装 |
| 测试签名 | Debug 专用 test-1 公钥通过验签，且实际目标允许 Debug 测试信任 | 仅隔离测试环境自动识别为测试签名，不冒充官方 |
| 未验证来源 | `manifest.sig` 缺失、未知 keyId 或签名不匹配 | 必须先通过全部硬校验；逐包默认不许可，用户明确勾选才可安装，列表及结果持续标记未验证 |
| 硬校验失败 | ZIP、路径、大小、清单、文件哈希、兼容能力、资源或动态模板不允许 | 始终拒绝；用户同意也不能强装 |

正式公钥资源为 `app/src/main/assets/theme-trust/official-1.der`；test-1 仅 `app/src/debug/assets/theme-trust/test-1.der`。两构建源集的 ThemeTestTrust 分别控制测试信任，Release 永不自动认可 test-1；Release 中仅当签名来源未验证、所有硬校验通过且用户明确逐包授权时，才可按**未验证来源**处理。没有忽略验证的隐含模式或可由包声明的信任标签。

keyId 是公钥查找标识，不是公钥本身或信任证明；不信任主题包自带公钥。P-256 公钥为 DER X.509 SubjectPublicKeyInfo。官方签发私钥不在源码、主题包、APP或日志中，不向主题作者分发。主题签名与 APK 发布签名是两个独立信任域；签名证明清单来源和完整性，不加密内容。未来可信公钥轮换尚未实现；推荐随 APP 受信版本更新发布公钥列表，不开放任意远程或包内公钥信任。

## 2. 主题包格式及不可绕过的硬门禁

`.jdtheme` 是受限 ZIP，必须含 manifest.json、global.json、home.json，按清单可含 diary/day-header.json、diary/entry.json 和本地 PNG/WebP 素材。manifest.sig 对正式签名包必需；个人无签包可以省略。清单记录稳定 ID、单调版本、协议/兼容能力、每个载荷相对路径、字节数及 SHA256。签名校验原始 UTF-8 manifest 字节，不以重新序列化后的 JSON 代替；文件集合须与清单完全闭合。

- `ThemePackageVerifier` 检查 ZIP 中央目录/本地头、CRC、长度/实际解压、相对路径、大小写及重复冲突、异常条目、链接/特殊文件、ZIP64/分卷等限制。压缩包最大10MiB、总展开30MiB、100条文件上限；manifest/JSON最大256KiB，签名文件若存在仍受144字节上限。
- `StrictJson` 验证严格UTF-8、重复键、深度/节点/数值等解析预算。清单声明与真实载荷逐项大小/SHA256匹配，禁止未声明文件与保留 builtin.* ID。
- 兼容性：schemaVersion=1、homeContractVersion=1、globalFormat=DTCG-2025.10；最低 App versionCode、最低 renderer 和必需 capability 必须由当前实现支持。layout.visual.v2 与 minRendererVersion≥2 一致；assets.variant.v1 要求对应视觉/资源能力。不兼容不因用户许可而放行。
- `ThemeRuntimeValidator` 在浅/深两态以实际受限合成投影技术预检 DTCG、DivKit、原生 slot、正文必要字段、颜色/渐变对比及有效 Feed 宽度。以320dp几何预算检查固定兄弟宽度、边距、嵌套padding、权重和实际原生Feed/frame inset，保护正文最小空间；不能隐藏/裁切必需正文及业务入口。
- 主题只能使用已批准的布局节点、变量作用域、有限样式与真实本地资源；禁止任意表达式、代码、网络、外部 URI、路径穿越、任意业务动作。动态日期动作只允许受限 open_day 并由宿主验证真实key/date。LocalThemeImages 仅允许当前包内声明的本地图片，Coil 网络加载依赖已排除；原业务网络由宿主管理。
- 校验通过不等于官方审核或所有设备视觉完美。当前不提供 APP 内可见合成主题预览，技术预检仍保留。真实首页渲染还有独立健康门禁。

个人制作时请复制独立 src、使用新版 `pack-unsigned` 重新生成真实 manifest/文件哈希（不同内容使用新ID或递增version），然后选择安装。直接篡改旧签名包载荷但沿用旧清单，会命中不可放行的哈希校验。CLI 的 check-unsigned 只是预检，不替代 Android 完整验证和实际渲染。

## 3. 安装、确认与取消

1. 用户在原生主题管理通过 Android SAF 选择本地文件。单批最多16项、压缩读取累计64MiB、展开累计128MiB；这是文件选择，不扫描 Downloads、不授予广泛目录访问权限。上次文件URI仅是 provider 目录提示，不持久获取任意文件访问能力，且该本机提示不参与系统备份。
2. `ThemeManager.prepareBatch` 使用独立批次令牌、专用 staging，从真实 provider 逐项读取后预检；外部读取不持全局状态锁，可明确取消准备，尝试使用 cancellation signal/流关闭和超时。不能保证每个故障外部 provider 都立即响应取消，但旧 worker 不可发布到新的批次。
3. 真实预检按项返回签名来源及成功/错误/相同版本等状态；未验证来源复选默认关闭，只接受用户明确选择的索引。未授权未验证项不提交，与同批其他有效项独立；硬错误不提供许可。取消预检不安装、不自动应用。
4. 确认后再对暂存内容及指纹复核，同文件系统原子提交版本目录。相同 ID + version + 确切内容指纹为幂等，内容不同拒绝，不静默覆盖官方或个人主题；更新使用新版本，与原版本并存。提交失败清理本次暂存，保留已有主题；安装不会自动应用，不删除用户原下载文件。

## 4. 独立授权账本和本地存储

```text
Context.noBackupFilesDir/
├── themes/
│   ├── versions/<id>/<version>/      已安装主题的不可变内容
│   └── staging/<uuid>/               本次暂存及清理
└── theme-authorizations/<id>/<version> 独立未验证安装授权
files/datastore/theme_settings.preferences_pb
    active / lastKnownGood / pending / appearanceMode
```

- 未验证授权不是主题清单中的字段，更不能只凭同一 ID、版本或自报“已审核”跳过签名。ThemeFingerprint 绑定原始 manifest SHA256 与签名缺失/存在（存在时 SHA256）；真实载荷已由 manifest 的文件哈希闭包固定。账本独立于主题目录，只有用户明确允许该项且提交成功才建立。
- 未验证目录在账本缺失/写入失败时不视为允许使用。即使安装目录已被注入，仍必须在启动/选择时对真实包内容、安全及独立授权做完整重验；原 manifest、签名或载荷被替换不能静默获得新授权。旧有效正式签名包无需未验证账本即可按内置公钥正常复核。
- `ThemeLocalStore` 提交顺序保证未验证目录在授权持久前不可加载；失败尝试清除未完成目录，额外暂存清理可在下次启动重试。已获授权的旧内容不表示用户同意替换成不同内容。
- 卸载仅允许非活动、非 pending 的外部版本，确认后撤销对应授权并删除/清理该版本，内置不可卸载；不删除原下载文件、其他版本或日报。应用同包名/同签名升级且不清数据时保留安装与授权目录，再按新 App 的实际兼容条件复核；不兼容版本不得应用，活动失效回内置。主题文件及授权独立于既有日报和系统备份。

## 5. 切换与真实渲染健康确认（累计 v12/v13）

- 选择主题先重新验包（含未验证独立授权、兼容/运行时语义校验），预检失败保留原活动主题并提示。
- 成功后保存 pending 与新的 revision；管理页即时继承候选全局样式/选中状态，**不自动跳到首页**。尚未开始首页渲染的 pending 在重启时可以恢复候选。
- 用户正常返回首页且 HOME NavEntry 为 RESUMED 时，先持久化 pendingRenderStarted，然后允许真实 DivKit 首页和日报渲染。只有当前 key/revision 的实际健康回执完成，才更新 active/lastKnownGood 并清 pending；不能凭 UI 点击直接标记健康。陈旧回调不得覆盖更新候选。
- 若已开始渲染但未完成重启、活动包已损坏、布局/实际渲染失败，则按受控回退使用内置默认；必要时原生应急显示，不删除用户日报或错误主题文件。选择旧 active 可取消尚未确认的候选。
- DataStore 和内存 Flow 的关键状态事务保持一致并区分协程取消；安装准备/外部 I/O 不因短事务保护而不可取消。

## 6. 对应源码与验证要求

- `data/theme/ThemePackageVerifier.kt`、`StrictJson.kt`、`domain/theme/ThemePackageTypes.kt`：清单、签名、完整性和兼容。
- `data/theme/ThemeLocalStore.kt`、`ThemeManager.kt`、`ThemePreferencesStore.kt`：安装、授权、启动、选择、健康确认和卸载。
- `ui/theme/ThemeRuntimeValidator.kt`、`ThemeLayout.kt`、`LocalThemeImages.kt`：布局、色彩、图片等硬门禁。
- `ui/theme/ThemeHost.kt`、`ThemeRenderer.kt`：真实主题 session/首页渲染门禁；`ui/theme/management/ThemeManagementScreens.kt`：逐包授权、状态标签、管理交互。
- `ThemePackageVerifierTest`、`ThemeActivationStateTest`、`ThemePendingPreferencesTest`、`ThemeForegroundRenderGateTest`、`ThemeManagementUiTest` 等是安全和状态回归基础。专用 `ThemeVisualPackageValidationTest` / `ThemeUnverifiedVisualSecurityTest` 已迁至独立 `just-did-android-verification/android-fixtures/`，不再进入手机端默认仪器测试构建；专项复用仍需要真实隔离 .visual、显式 instrumentation gate 与合成包（见源文件类级 KDoc），不得在普通 .debug 或用户数据上运行。
- 开发验收记录统一管理于独立 `just-did-android-verification` 项目下的 `docs/history/android-theme-development/`，历史测试结论不替代本安全规范。正式交付仍需独立验证实体设备、OEM SAF 行为、外部 provider 与磁盘异常、正式签名升级和远端发布 CI 等边界。
