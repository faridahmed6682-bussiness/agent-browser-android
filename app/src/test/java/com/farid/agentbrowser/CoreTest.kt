package com.farid.agentbrowser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreTest {
    @Test fun providerDetect() {
        assertEquals("gemini", Pure.detectProvider("AIzaSyExampleKey123"))
        assertEquals("groq", Pure.detectProvider("gsk_example123"))
        assertEquals("openrouter", Pure.detectProvider("sk-or-v1-example"))
        assertEquals("nvidia", Pure.detectProvider("nvapi-example"))
        assertEquals("sambanova", Pure.detectProvider("sambanova:somekey123"))
        assertEquals("zai", Pure.detectProvider("zai:somekey123"))
        assertNull(Pure.detectProvider("randomtext123"))
        assertEquals("somekey123", Pure.extractKey("sambanova:somekey123"))
    }

    @Test fun approvalGate() {
        assertTrue(Pure.needsApproval("Pay now", "https://shop.example", "click", false))
        assertTrue(Pure.needsApproval("বিকাশে পেমেন্ট", "https://x.example", "click", false))
        assertTrue(Pure.needsApproval("Continue", "https://x.example/checkout", "click", true))
        assertTrue(Pure.needsApproval("ঠিক আছে", "https://x.example/payment", "click", false))
        assertFalse(Pure.needsApproval("Search", "https://x.example", "click", false))
        assertTrue(Pure.needsApproval("Submit", "https://x.example/cart", "click", true))
        assertTrue(Pure.needsApproval("Proceed", "https://x.example/anything", "click", true))
        assertTrue(Pure.needsApproval("Place order", "https://x.example", "click", false))
        assertFalse(Pure.needsApproval("Pay", "https://x.example", "scroll_down", false))
    }

    @Test fun sensitiveFields() {
        assertTrue(Pure.isSensitiveField("password", "", "", ""))
        assertTrue(Pure.isSensitiveField("text", "otp_code", "one-time-code", ""))
        assertFalse(Pure.isSensitiveField("text", "q", "", "Search"))
    }

    @Test fun filenameSanitize() {
        assertEquals("evil.apk", Pure.sanitizeFilename("../../evil.apk"))
        assertEquals("download", Pure.sanitizeFilename("../"))
        assertFalse(Pure.sanitizeFilename("a/b\\c:d.pdf").contains("/"))
    }

    @Test fun urlNormalize() {
        assertNull(Pure.normalizeUrl("javascript:alert(1)"))
        assertNull(Pure.normalizeUrl("file:///etc/passwd"))
        assertNull(Pure.normalizeUrl("intent://x"))
        assertEquals("https://example.com", Pure.normalizeUrl("example.com"))
        assertTrue(Pure.normalizeUrl("ঢাকা আবহাওয়া")!!.contains("google.com/search"))
    }

    @Test fun trainingRedact() {
        val out = Pure.redactForTraining("mail me at a@b.com or 01712345678")
        assertFalse(out.contains("a@b.com"))
        assertFalse(out.contains("01712345678"))
    }

    @Test fun pageRedactLongAndOtp() {
        val out = Pure.redact("Your OTP is 123456 " + "x".repeat(5000))
        assertFalse(out.contains("123456")); assertTrue(out.length > 1000)
        assertTrue(Pure.containsSecret("otp 123456"))
        assertFalse(Pure.needsApproval("Post", "https://x.example", "click", false))
    }

    @Test fun actionParse() {
        val a = ActionParser.parse("```json\n{\"action\":\"click\",\"index\":3,\"reason\":\"go\"}\n```")
        assertEquals("click", a?.action); assertEquals(3, a?.index)
        val b = ActionParser.parse("{\"action\":\"type\",\"index\":1,\"text\":\"hello \\\"x\\\"\"}")
        assertEquals("hello \"x\"", b?.text)
        assertNull(ActionParser.parse("{\"action\":\"eval\",\"index\":1}"))
        assertNull(ActionParser.parse("no json"))
    }
}
