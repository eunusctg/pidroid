package dev.homedroid

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.net.InetAddress

class DiscourseMailCoreTest {
    @Test fun parseSettingsValidatesAndNormalizesFields() {
        val input = JSONObject()
            .put("adminEmail", "admin@myforum.org")
            .put("notificationEmail", "noreply@myforum.org")
            .put("publicHostname", "https://Forum.MyForum.Org/")
            .put("forceHttps", true)
            .put("smtpAddress", "smtp.gmail.com:587")
            .put("smtpPort", 587)
            .put("smtpUsername", "admin@myforum.org")
            .put("smtpPassword", "app-pass-'with'-quote$")
            .put("smtpAuth", "login")
            .put("smtpTlsMode", "starttls")
        val res = DiscourseMailCore.parseSettings(input).getOrThrow()
        assertEquals("admin@myforum.org", res.settings.adminEmail)
        assertEquals("forum.myforum.org", res.settings.publicHostname)
        assertEquals("smtp.gmail.com", res.settings.smtpAddress)
        assertEquals("myforum.org", res.settings.effectiveSmtpDomain)
        assertEquals("app-pass-'with'-quote$", res.passwordUpdate)
        assertFalse(res.clearPassword)
    }

    @Test fun parseSettingsRejectsInjectionAndInvalidInputs() {
        fun bad(o: JSONObject) = assertTrue(o.toString(), DiscourseMailCore.parseSettings(o).isFailure)
        bad(JSONObject().put("adminEmail", "not-an-email"))
        bad(JSONObject().put("adminEmail", "a@b.com\r\nBcc:evil@x.com"))
        bad(JSONObject().put("adminEmail", "a@b.com").put("smtpAddress", "smtp.x.com; rm -rf /"))
        bad(JSONObject().put("adminEmail", "a@b.com").put("smtpPort", 70000))
        bad(JSONObject().put("adminEmail", "a@b.com").put("smtpPassword", "pw\ninjected=1"))
        bad(JSONObject().put("adminEmail", "a@b.com").put("smtpTlsMode", "insecure"))
        bad(JSONObject().put("adminEmail", "a@b.com").put("smtpAuth", "cram"))
        bad(JSONObject().put("adminEmail", "a@b.com").put("publicHostname", "forum.com/path?x=1"))
    }

    @Test fun ssrfGuardBlocksLocalPrivateAndMetadataHosts() {
        assertTrue(DiscourseMailCore.isBlockedSmtpHostname("localhost"))
        assertTrue(DiscourseMailCore.isBlockedSmtpHostname("127.0.0.1"))
        assertTrue(DiscourseMailCore.isBlockedSmtpHostname("169.254.169.254"))
        assertTrue(DiscourseMailCore.isBlockedSmtpHostname("10.0.0.5"))
        assertTrue(DiscourseMailCore.isBlockedSmtpHostname("192.168.1.10"))
        assertTrue(DiscourseMailCore.isBlockedSmtpHostname("::1"))
        assertTrue(DiscourseMailCore.isBlockedAddress(InetAddress.getByName("172.16.5.4")))
        assertFalse(DiscourseMailCore.isBlockedSmtpHostname("smtp.gmail.com"))
        assertFalse(DiscourseMailCore.isBlockedSmtpHostname("smtp.resend.com"))
    }

    @Test fun renderEnvFileSafelyQuotesSpecialCharacters() {
        val s = DiscourseMailCore.Settings(
            adminEmail = "admin@example.com",
            publicHostname = "forum.example.com",
            smtpAddress = "smtp.gmail.com",
            smtpPort = 587,
            smtpUsername = "user@example.com",
        )
        val env = DiscourseMailCore.renderEnvFile(s, "p'w$(whoami)")
        assertTrue(env.contains("DISCOURSE_ADMIN_EMAIL='admin@example.com'\n"))
        assertTrue(env.contains("DISCOURSE_SMTP_PASSWORD='p'\\''w\$(whoami)'\n"))
        assertTrue(env.contains("DISCOURSE_FORCE_HTTPS='true'\n"))
    }

    @Test fun buildMessageSanitizesHeadersAndDotStuffsBody() {
        val msg = DiscourseMailCore.buildMessage(
            from = "from@example.com\r\nX-Injected: yes",
            to = "to@example.com",
            subject = "Hello\nWorld",
            body = "Line 1\n.Leading dot\nLast",
            messageId = "id@example.com",
            date = "Sat, 20 Dec 2026 00:00:00 +0000",
        )
        assertTrue(msg.contains("From: <from@example.com X-Injected: yes>\r\n"))
        assertTrue(msg.contains("Subject: Hello World\r\n"))
        assertTrue(msg.contains("\r\n..Leading dot\r\n"))
        assertTrue(msg.endsWith("\r\n.\r\n"))
    }

    @Test fun securityStatusReflectsChecksAccurately() {
        val status = DiscourseMailCore.securityStatus(
            passwordLen = 16,
            viewerPasswordSet = true,
            firewallRuleCount = 2,
            discourseInstalled = true,
            discourseSmtpReady = false,
            discourseForceHttps = true,
            discoursePublicHost = "forum.example.com",
        )
        assertEquals(8, status.getInt("total"))
        assertEquals(7, status.getInt("passed"))
    }
}
