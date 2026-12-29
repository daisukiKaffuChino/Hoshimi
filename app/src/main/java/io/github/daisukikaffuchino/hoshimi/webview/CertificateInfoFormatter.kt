package io.github.daisukikaffuchino.hoshimi.webview

import android.content.Context
import android.net.http.SslCertificate
import io.github.daisukikaffuchino.hoshimi.R
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * Formats an [SslCertificate] into a human-readable summary shared by the site
 * certificate dialog and the interactive SSL warning dialog.
 */
object CertificateInfoFormatter {
    fun format(context: Context, cert: SslCertificate): String {
        val dateFormat = SimpleDateFormat("yyyy年M月d日 HH:mm", Locale.getDefault())
        val issued = cert.validNotBeforeDate?.let { dateFormat.format(it) } ?: "-"
        val expires = cert.validNotAfterDate?.let { dateFormat.format(it) } ?: "-"
        val subject = cert.issuedTo
        val issuer = cert.issuedBy

        return buildString {
            append(context.getString(R.string.cert_section_subject)).append('\n')
            append(context.getString(R.string.cert_field_cn)).append('\n')
            append(subject?.cName?.ifBlank { "-" } ?: "-").append('\n')
            append(context.getString(R.string.cert_field_o)).append('\n')
            append(subject?.oName?.ifBlank { "-" } ?: "-").append('\n')
            append(context.getString(R.string.cert_field_ou)).append('\n')
            append(subject?.uName?.ifBlank { "-" } ?: "-").append("\n\n")

            append(context.getString(R.string.cert_section_issuer)).append('\n')
            append(context.getString(R.string.cert_field_cn)).append('\n')
            append(issuer?.cName?.ifBlank { "-" } ?: "-").append('\n')
            append(context.getString(R.string.cert_field_o)).append('\n')
            append(issuer?.oName?.ifBlank { "-" } ?: "-").append("\n\n")

            append(context.getString(R.string.cert_section_validity)).append('\n')
            append(context.getString(R.string.cert_field_issued)).append('\n')
            append(issued).append('\n')
            append(context.getString(R.string.cert_field_expires)).append('\n')
            append(expires)
        }
    }
}
