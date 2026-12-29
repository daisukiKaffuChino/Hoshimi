package io.github.daisukikaffuchino.hoshimi.legal

import android.content.Context
import android.widget.ScrollView
import android.widget.TextView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import io.github.daisukikaffuchino.hoshimi.R

/**
 * Clean-room Terms of Use and Privacy Policy texts for Hoshimi, reflecting its
 * local-first, no-account, no-telemetry architecture.
 */
object LegalDocuments {

    const val TERMS_OF_USE_BODY: String = """星见浏览器（Hoshimi）使用协议
更新日期：2026 年 12 月 29 日

欢迎使用星见浏览器（Hoshimi，以下简称“本软件”）。在开始使用前，请仔细阅读本协议及《隐私政策》。点击“同意并继续”或继续使用本软件，即表示您已理解并同意接受上述条款约束。

一、协议范围与许可
1.1 本协议适用于您安装、使用本软件及相关本地浏览功能的过程。
1.2 本软件依据仓库中的 MIT + No Capture License (MITNC-1.1) 协议发布。在遵守该协议前提下，您可以免费使用、复制、修改或分发本软件，但应保留版权声明与完整许可条款。

二、服务内容与软件获取
2.1 本软件为轻量化本地浏览器，提供网页浏览、标签管理、书签与历史、下载管理、广告规则拦截、用户脚本、扫码及本地 AI 对话入口等功能。
2.2 请从项目官方仓库或您信任的渠道获取安装包；通过未经验证的第三方渠道获取的修改版可能存在安全隐患，相关风险由使用者自行承担。
2.3 本软件内置开源依赖组件遵循各自原许可协议，可在「设置 → 关于 → 开源许可」中查阅。

三、用户行为规范
3.1 您在使用本软件访问网络、下载内容或运行用户脚本时，应当遵守所在地区的法律法规及目标网站的使用规范。
3.2 您不得利用本软件从事侵害他人合法权益、传播恶意程序或干扰网络服务正常运行的行为。

四、第三方内容与免责说明
4.1 本软件仅提供浏览与本地工具能力，不对第三方网站、广告过滤订阅规则、用户脚本或您自行配置的第三方 AI / 翻译接口的安全性、准确性及合法性作出担保。
4.2 如您主动开启“忽略 SSL 证书错误”、加载外部未知脚本或配置第三方接口密钥，由此产生的风险与损失需自行评估并承担。
4.3 因网络环境、系统 WebView 组件或外部站点限制导致的加载异常或数据损坏，本软件在法律允许范围内不承担间接或附带责任。

五、终端安全
5.1 建议及时更新系统 Android System WebView 与操作系统安全补丁，并妥善保管本地设备锁屏与导出备份文件。

六、条款更新与联系
6.1 随着功能演进，本协议可能适时更新，您可在「设置 → 关于 Hoshimi → 使用协议」随时查阅最新版本。
6.2 项目仓库：https://github.com/daisukiKaffuChino/Hoshimi"""

    const val PRIVACY_POLICY_BODY: String = """星见浏览器（Hoshimi）隐私政策
更新日期：2026 年 12 月 29 日

星见浏览器（Hoshimi，以下简称“本软件”）坚持本地优先设计。我们不设账号系统，不运营云同步服务器，也不集成任何统计、广告或崩溃上报 SDK。

一、我们如何处理数据
1.1 本地存储：书签、浏览历史、标签状态、下载记录、广告规则、用户脚本及浏览器设置仅保存于您设备的本地应用目录中，不会上传至开发者服务器。
1.2 敏感字段保护：保存的站点密码与第三方接口凭据使用 Android KeyStore AES-GCM 密钥在本地加密存储，可随时在应用内查看、导出或彻底删除。
1.3 无痕浏览：在支持多配置文件的系统 WebView 环境下，无痕标签使用独立隔离配置文件存储 Cookie 与网页缓存；最后一个无痕标签关闭后立即销毁，不写入历史记录或持久标签表。
1.4 内核与外部组件检测：仅在本地读取系统 WebView 版本信息（用于在关于页展示及启用兼容能力），并按需查询可用 TTS 引擎、外部下载器或浏览器应用，绝不上传应用列表。
1.5 剪贴板与扫码：仅在您主动粘贴、分享或打开扫码功能时在本地读取相应内容或图像，不后台监测剪贴板。

二、设备权限说明
• 网络权限：访问网页、下载文件与拉取您订阅的规则或您主动发起的翻译 / AI 请求（必需）。
• 通知权限：用于展示下载进度、完成提醒与网页朗读前台服务控制条（Android 13 及以上首次启动时需开启，后续您可随时在系统设置中调整）。
• 相机权限：仅在打开扫一扫或网页请求摄像头并经您授权时调用（可选）。
• 麦克风与位置权限：仅在网页主动申请且经您逐次确认时调用（可选）。
• 请求安装应用权限：仅在您点击下载完成的 APK 安装包时由系统触发（可选）。

三、第三方服务说明
当您主动使用网页搜索、广告规则订阅、网页翻译（Microsoft / 彩云小译 / Google）、用户脚本外部请求或 AI 助手时，您的设备会直接与对应第三方服务通信，相关数据处理受对应服务商的隐私政策约束。本软件本身不经手、不存储这些通信内容。

四、数据管理与清除
您随时可以在「设置 → 隐私与安全」或「清除浏览数据」中清理缓存、Cookie、网页存储、历史记录与密码；卸载本软件即可移除全部应用私有数据。

五、政策更新与联系
本政策可随时在「设置 → 关于 Hoshimi → 隐私政策」中查阅。
项目仓库：https://github.com/daisukiKaffuChino/Hoshimi"""

    fun showTermsDialog(context: Context) {
        showDocumentDialog(
            context = context,
            titleRes = R.string.about_terms_title,
            body = TERMS_OF_USE_BODY
        )
    }

    fun showPrivacyDialog(context: Context) {
        showDocumentDialog(
            context = context,
            titleRes = R.string.about_privacy_title,
            body = PRIVACY_POLICY_BODY
        )
    }

    private fun showDocumentDialog(context: Context, titleRes: Int, body: String) {
        val density = context.resources.displayMetrics.density
        val padH = (20f * density).toInt()
        val padV = (12f * density).toInt()
        val textView = TextView(context).apply {
            setPadding(padH, padV, padH, padV)
            setTextIsSelectable(true)
            setTextAppearance(R.style.TextAppearance_Hoshimi_BodySmall)
            setLineSpacing(0f, 1.35f)
            text = body
        }
        val scrollView = ScrollView(context).apply { addView(textView) }
        MaterialAlertDialogBuilder(context)
            .setTitle(titleRes)
            .setView(scrollView)
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }
}
