# MiPayCard KSU Edition 1.3.6-KSU

包名 `com.hy.mipaycard`，versionCode 63。原项目作者 gddhy，原应用名「MiPay 卡面工具」。本版与已交付的 1.3.4-KSU、1.3.5-KSU 使用同一独立构建证书。原始说明、项目资源、代码内署名、应用内用户协议和隐私政策入口均随源码保留。[上游仓库](https://github.com/gddhy/MiPayCard)

## 从已安装的 KSU 版升级

直接打开本版 APK 选择「更新」，或使用下方命令覆盖安装。这样可以保留首次原图备份、未完成操作的恢复记录及设置。升级后打开卡面工具，即可看到两张内置卡面和已有的个人素材。

```sh
adb install -r MiPayCard-1.3.6-KSU.apk
```

## 1.3.6-KSU 首页图片修复

1.3.3 / 60 自带「招行初音卡」和「天依柠檬卡」。此后上游停用了这两项的初始化与列表绑定，1.3.5-KSU 的首页只枚举个人素材目录。目录为空时，网格没有任何条目。[原版首页](https://github.com/gddhy/MiPayCard/blob/d6d094c85c5901cb07530b213f1644e555ad044b/app/src/main/java/com/hy/mipaycard/MainActivity.java#L205-L218)

- 首页从 APK 中直接显示原版两张 WebP 素材，图像字节保留原样。显示内置图无需 Root、网络或存储授权。点选图片后，工具才为后续操作生成私有文件副本。
- 从首页点「选择图片」，勾选「保存到列表」，再点「仅保存」，即可把自己的图片加入首页。选择「直接应用」仍会打开当前设置的卡面选择界面。「新-MiPay」模式也可以先保存素材。
- 已有整批素材可通过右上角菜单的「选择外部卡面目录」授权。应用自己的素材目录在 Android 12 机主用户下一般为 `Android/data/com.hy.mipaycard/files/Pictures/MiPayCard/List`。两个来源可同时展示。重新进入首页或下拉可刷新。
- 本地自定义素材按图片内容识别，支持无扩展名和大写扩展名的图片。文档提供者用通用 MIME 类型返回图片时，工具会读取图片头。外部目录暂时无法读取时，首页仍能展示内置图和可用的本地素材。

## 1.3.5-KSU 的缓存路径修复

1.3.4-KSU 的真机诊断显示，普通 `/system/bin/su -c 'id -u'` 返回 0，两款小米应用均能取得版本，目录检查先于图片复制失败。1.3.4 只在普通 SU 的挂载视图下逐级检查固定的 `/data/data` 路径。Shell 的 `test -e` 遇到缺失项或查找被拒时都可能为假，旧版把这个结果一律报告为「目录不存在」。报告缺少失败的路径层级，也没有另一个挂载视图的对照。

- 1.3.5 优先采用系统为目标包报告的当前用户凭据加密数据路径。内置存储使用 `/data/user/<当前用户>/<包名>`，机主用户还可使用原来的 `/data/data/<包名>`。系统若明确报告迁移到可采纳存储的同用户安装卷，则只检查该卷。所有路径使用原有的 `cache/image_manager_disk_cache` 及 `*.0` 规则。
- 正常的 SU 视图可枚举时就使用它。小米目标在普通视图下的候选路径均不可见或不可访问时，工具用同一个 SU 可执行文件验证 `su -M -c 'id -u'`，成功取得 UID 0 后再只读探测。两种挂载视图下可见的目录是否相同取决于设备配置。诊断比较当前进程与 init 的挂载命名空间标识，读取受限时会显示「挂载视图标识不可读」。[KernelSU 选项实现](https://github.com/tiann/KernelSU/blob/0c0fdb960178fa12d80d6cbcfdcb6ad8be6a865d/userspace/ksud/src/su.rs#L338-L341)
- 每次探测显示模式、完整候选路径、出错的路径层级和退出码。41 表示该视图查找该层级得到「无此项」，40 表示目录存在但无法读取，42 表示拒绝或无法进入路径，49 表示系统未提供足以判断的结果。升级前保留的最近错误单独标注。
- 选定路径和 SU 模式后，枚举、读取、备份、替换和恢复会在同一次操作中固定使用它们。每条后续命令先核对目录的设备号与 inode。目录被换掉时以 46 结束，写入不会改投其他位置。可读的空目录直接报告零张图片。

## 从原作者版本安装及日常使用

1. 先把需要保留的自定义素材复制到自己管理的目录。Android 卸载会清除工具私有数据和应用专属外部目录。若曾用旧版把智能卡缓存目录设成只读，可先用旧版的「阻止替换 → 恢复默认」还原当时设置的目录权限。
2. 已装原作者签名版本时，先卸载**卡面工具**。智能卡和小米钱包可继续保留。安装本次提供的 APK。Android 设置中允许所用文件管理器安装应用，或使用下方的 ADB 命令。
3. 打开一次小米智能卡中的卡片，让它生成图片缓存。在 KernelSU 管理器中给新安装的卡面工具授予超级用户权限。
4. 打开卡面工具的「设置 → 卡面诊断」。智能卡项应显示 SU 路径、`id -u → 0`、目标应用版本、目录访问状态、候选数、复制读取数、有效图片数。报告可通过「复制报告」复制。
5. 「选择图片」支持 Android 系统图片/文档选择器。先预览，再点选要替换的卡面。设置中可开启关联替换。长按一张卡面可恢复它的备份，「设置 → 恢复默认」可恢复当前目标内全部有备份且仍在缓存中的卡面。
6. 「立即生效」沿用重开目标应用的操作习惯。开启时，卡面写入成功后工具会请求停止目标应用，请重新打开它查看。若系统拒绝刷新，界面会给出单独的提示。
7. 保留工具的应用数据即可保留备份。首次替换前已被其他工具修改的图片，其首次备份就是当时的内容。对从未由本工具备份的旧版卡面，可在单张恢复时确认移除该图片缓存，然后打开目标应用让它重新获取。重新获取取决于目标应用。

```sh
adb install MiPayCard-1.3.6-KSU.apk
```

同包名的签名冲突通常显示 `INSTALL_FAILED_UPDATE_INCOMPATIBLE`。本次构建证书的 SHA-256 为 `8084e71a0f1676ee5cd956532e99d5b45f027f1815e90347fb94b1de1d529cd4`。版本标签的注释记录原构建 APK 的 SHA-256。修改文件清单内的源码包摘要对应当时的源码归档，GitHub 自动生成的 ZIP 使用自己的归档格式。

## 原版故障定位

| 已核对的源码行为 | 在设备上可能看到的结果 |
| --- | --- |
| `cmdUtil.runRootShell` 启动交互式 `su`，等进程结束才依次读取 stderr 和 stdout，再将二者连同退出码拼成字符串 | 管道写满时会阻塞。SU 启动失败或返回其他拒绝文本时，旧 Root 判断仍可能通过 |
| `getTsmclient`、`getMiWallet` 使用 `cd` 后另起一行 `ls`，`makeLog` 从换行截取到下一个 `.0` 并替换文本 | 切换目录失败时仍可能枚举当前工作目录。额外输出、空格或特殊文件名会污染结果 |
| `SetCardNewActivity` 让 Root 把文件复制到外部应用目录，Android 11 及以后再递归 `chown`。复制命令的结果被丢弃，UI 只查看本地预览目录 | 授权、列目录、外部存储可见性、复制和预览读取中的多种故障都会落到同一条「设备不支持」提示 |
| 首页要求同时检测到小米智能卡和一加钱包才能避免兼容性提示 | 小米设备也会收到不准确的提示 |

这些行为可从上游源码确认。1.3.5-KSU 的真机诊断显示，默认 SU 在智能卡包目录返回 41。切换到系统挂载视图后，工具成功读取并解码了同一路径下的全部候选图片。

## 1.3.4-KSU 起的其他改动

- **Root 执行**。使用原生 Java `ProcessBuilder(su, "-c", command)`，先以退出码和 `id -u` 的精确数值验证 UID 0。优先尝试 `/system/bin/su`，兼容 PATH 中的 SU 及旧设备的 `/system/xbin/su`。标准输出按二进制读取，错误流和退出码独立保存。并发处理三个管道，单次命令超时 20 秒，超时、启动失败、授权失败和文件操作失败分开显示。
- **读取与预览**。仅枚举指定缓存目录第一层的普通 `*.0` 文件。通过 NUL 分隔记录处理空格、引号、中文和换行。打开后核对实际位置、文件类型、链接数与大小，再进行 Android 图片边界检查及采样解码。每张图片最多 16 MiB，最大 6400 万像素。空文件、无效图片和读取失败分别计数。
- **存储**。Root 与应用通过标准流传输数据。预览保存在应用私有缓存，临时目录权限为 0700，预览与备份图片为 0600。页面关闭会清理预览，进程重启后的首次读取会清理遗留预览。文档选择器直接打开授权的内容 URI，用私有副本接续裁剪及预览。
- **替换与恢复**。整组原图备份完毕后才开始替换。首次备份保存在工具私有 `files/card-backups`。每组另存操作前的快照与事务记录。新图片在目标缓存所在文件系统内暂存，核对 SHA-256、属主、属组、权限和 SELinux 标签后使用重命名提交，再读回摘要。关联组中途失败时回退已写入的成员。若 Root 中断，获得权限后的下一次卡面操作会重试回退。若钱包同时刷新卡面，工具保留外部更新，并保存最近一次冲突快照。
- **权限**。「阻止替换」现在控制本次选中图片的写权限，以前的整个目录锁定改为图片级保护。恢复备份时还原原图片权限。暂存文件需要时继承原图片属主与安全标签，提交前校验原图片的权限与安全标签。
- **原有入口**。保留默认文字列表、预览列表、带图标题界面、小米钱包及一加适配、自定义图片、裁剪、名称表、中文同名关联及水印。水印绘制在用户选中的素材上。小米钱包仍按原有实验性图片路径处理，是否存在取决于钱包版本。
- **按需运行**。卡面操作排入串行工作线程，空闲后线程退出。诊断通过只读接口检查目标目录。使用随包的原有卡面名称表，移除启动时反复尝试下载名称表的请求。保留上游已有的手动链接和系统磁贴入口。此版本无需安装任何 Root 模块。
- **版本依据**。上游 `1.3.3 / 60` 对应提交 `d6d094c85c5901cb07530b213f1644e555ad044b`。源码基于上游 `aa6384dc948490ebb3326f23805354aa8c8e157e`，含一加适配及更新的名称表，上游已停用首页在线卡面等入口。该提交仍名为 `1.3.3`，versionCode 已为 61。1.3.4-KSU 采用 61，1.3.5-KSU 采用 62，1.3.6-KSU 采用 63，均使用 code 60 的 targetSdk 30。[code 60 源码](https://github.com/gddhy/MiPayCard/tree/d6d094c85c5901cb07530b213f1644e555ad044b) · [改造基线](https://github.com/gddhy/MiPayCard/tree/aa6384dc948490ebb3326f23805354aa8c8e157e)

## 编译与签名

构建环境为 Debian 13 x86_64、Azul Zulu OpenJDK 17.0.15、Gradle Wrapper 7.4、Android Gradle Plugin 7.3.1、Android SDK Platform 30 修订 3、Build Tools 30.0.3、Platform Tools 35.0.2。最低 API 19，targetSdk 和 compileSdk 均为 30。测试使用 JUnit 4.13.2、Robolectric 4.11.1 和 API 31 原生图形模式。首次构建需要下载 Gradle 与 Maven 依赖，构建仓库包括 Google Maven、Maven Central 和上游 uCrop 使用的 JitPack。

在克隆或解压后的项目根目录执行以下命令。环境中应提供 JDK 17 和 Android SDK。示例中的 `ANDROID_HOME` 为本机 SDK 路径。

```sh
sdkmanager "platform-tools" "platforms;android-30" "build-tools;30.0.3"
./gradlew --no-daemon clean :app:testDebugUnitTest :app:assembleRelease
```

发行版使用独立的 RSA 3072 位密钥。以下命令可用自己的密钥重复构建和签名流程。首次运行 `keytool` 会提示设置口令，后续发布请使用已保存的同一密钥。换用自己的证书会产生不同的 APK 摘要。

```sh
keytool -genkeypair -storetype PKCS12 -keystore mipaycard-local.p12 \
  -alias mipaycard-ksu -keyalg RSA -keysize 3072 -sigalg SHA256withRSA \
  -validity 10000 -dname "CN=MiPayCard KSU Edition Local Build"

BT="$ANDROID_HOME/build-tools/30.0.3"
"$BT/zipalign" -f 4 app/build/outputs/apk/release/app-release-unsigned.apk mipaycard-aligned.apk
"$BT/apksigner" sign --ks mipaycard-local.p12 --ks-key-alias mipaycard-ksu \
  --v4-signing-enabled false --out MiPayCard-1.3.6-KSU.apk mipaycard-aligned.apk
"$BT/apksigner" verify --verbose --print-certs MiPayCard-1.3.6-KSU.apk
"$BT/zipalign" -c 4 MiPayCard-1.3.6-KSU.apk
sha256sum MiPayCard-1.3.6-KSU.apk
```

## 测试与真机验收

测试记录和真机清单见 [KSU-Tests.md](KSU-Tests.md)。[CHANGED-FILES.txt](CHANGED-FILES.txt) 分别列出相对 1.3.5-KSU 交付源码的增量和相对上游基线的完整改动。

## 署名及许可证

Git 仓库上述两个版本均未附项目级 LICENSE 或 COPYING。保留原 README、源码中的作者注释及第三方来源说明。应用中保留了原作者的用户协议和隐私政策链接。仓库未声明可供本版代为授予的开源许可证。[用户协议](https://gddhy.net/mipaycard/license) · [隐私政策](https://gddhy.net/mipaycard/privacy)
