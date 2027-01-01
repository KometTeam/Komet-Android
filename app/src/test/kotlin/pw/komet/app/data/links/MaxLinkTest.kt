package pw.komet.app.data.links

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pw.komet.app.data.links.MaxLink.Content
import pw.komet.app.data.links.MaxLink.Kind

class MaxLinkTest {
    @Test
    fun invite() {
        val url = "https://max.ru/join/Kx7pQ2vLm9RtW4sYb8NcZ3hFgD6jE1uAoV5iT0yXwPq"
        assertEquals(Content(Kind.Invite, url, url), MaxLink.parse(url))
    }

    @Test
    fun invitesUseOnlyTheSdkTokenAndRejectExtraPathSegments() {
        val url = "https://max.ru/join/aB-c_123"
        assertEquals(Content(Kind.Invite, url, url), MaxLink.parse("https://www.max.ru/join/aB-c_123/?ref=test#here"))
        assertNull(MaxLink.parse("$url/extra"))
        assertNull(MaxLink.parse("max.ru/join/a%2Fb"))
        assertNull(MaxLink.parse("max.ru/join/" + "a".repeat(2049)))
    }

    @Test
    fun schemelessAndWww() {
        val expected = Content(Kind.Public, "https://max.ru/durov", "https://max.ru/durov", baseUrl = "https://max.ru/durov")
        assertEquals(expected, MaxLink.parse("max.ru/durov"))
        assertEquals(expected, MaxLink.parse("https://www.max.ru/durov"))
        assertEquals(expected, MaxLink.parse("http://max.ru/durov"))
    }

    @Test
    fun publicNameWithAt() {
        val link = MaxLink.parse("https://max.ru/@durov") as Content
        assertEquals(Kind.Public, link.kind)
    }

    @Test
    fun posts() {
        assertEquals(
            Content(Kind.Post, "https://max.ru/news/123", "news/123", baseUrl = "https://max.ru/news", messageId = 123),
            MaxLink.parse("https://max.ru/news/123"),
        )
        assertEquals(
            Content(Kind.Post, "https://max.ru/c/-42/7", "/c/-42/7", baseUrl = "https://max.ru/c/-42", messageId = 7),
            MaxLink.parse("https://max.ru/c/-42/7"),
        )
    }

    @Test
    fun userLink() {
        assertEquals(Kind.User, (MaxLink.parse("https://max.ru/u/abc") as Content).kind)
    }

    @Test
    fun idForms() {
        assertEquals(MaxLink.ContactId(5), MaxLink.parse("https://max.ru/?uid=5"))
        assertEquals(MaxLink.ChatId(-9), MaxLink.parse("https://max.ru/?cid=-9"))
    }

    @Test
    fun appSchemes() {
        val url = "https://max.ru/join/abc"
        assertEquals(Content(Kind.Invite, url, url), MaxLink.parse("komet://join/abc"))
        assertEquals(Content(Kind.Invite, url, url), MaxLink.parse("max://max.ru/join/abc"))
    }

    @Test
    fun callLinksKeepTheCaseOfTheIdAndDiscardTracking() {
        val url = "https://max.ru/joincall/AbC-12_x.9"
        for (link in listOf(
            url, "max.ru/joincall/AbC-12_x.9", "https://www.max.ru/joincall/AbC-12_x.9/?ref=1#here",
            "komet://joincall/AbC-12_x.9", "max://joincall/AbC-12_x.9?startapp=foo",
            "komet://max.ru/joincall/AbC-12_x.9", "max://max.ru/joincall/AbC-12_x.9",
        )) {
            assertEquals(link, MaxLink.Call(url), MaxLink.parse(link))
        }
        assertEquals(MaxLink.Call("https://max.ru/joincall/123"), MaxLink.parse("max.ru/joincall/123"))
        val longest = "https://max.ru/joincall/" + "a".repeat(256)
        assertEquals(MaxLink.Call(longest), MaxLink.parse(longest))
    }

    @Test
    fun malformedCallLinksNeverFallThroughToPublicNamesOrPosts() {
        for (link in listOf(
            "https://example.com/joincall/abc", "https://max.ru.example.com/joincall/abc",
            "http://max.ru/joincall/abc", "https://user@max.ru/joincall/abc", "https://max.ru:123/joincall/abc",
            "max.ru/joincall", "max.ru/joincall/?start=1", "komet://joincall", "max://joincall/",
            "max.ru/joincall//abc", "komet://joincall//abc", "max://joincall/abc/123",
            "max.ru/joincall/abc/extra", "max.ru/joincall/a%2Fb", "max.ru/joincall/a+b",
            "max.ru/joincall/.", "max.ru/joincall/..", "max.ru/joincall/" + "a".repeat(257),
        )) {
            assertNull(link, MaxLink.parse(link))
        }
    }

    @Test
    fun sdkCallLinkMayBeAnAddressOrJustAnId() {
        val url = "https://max.ru/joincall/Zz9"
        assertEquals(url, MaxLink.callUrl(url))
        assertEquals(url, MaxLink.callUrl("Zz9"))
        assertEquals(url, MaxLink.callUrl("joincall/Zz9"))
        assertNull(MaxLink.parse("Zz9"))
        assertNull(MaxLink.callUrl(null))
        assertNull(MaxLink.callUrl(""))
        assertNull(MaxLink.callUrl("https://example.org/joincall/abc"))
        assertNull(MaxLink.callUrl("https://max.ru/join/abc"))
    }

    @Test
    fun notOurs() {
        assertNull(MaxLink.parse("https://example.com/join/abc"))
        assertNull(MaxLink.parse("https://max.ru/privacy"))
        assertNull(MaxLink.parse("https://max.ru/:settings"))
        assertNull(MaxLink.parse("https://max.ru/stickerset/x"))
        assertNull(MaxLink.parse("https://max.ru/:webapp:root"))
        assertNull(MaxLink.parse("https://max.ru/"))
        assertNull(MaxLink.parse("max.rux/a"))
    }

    @Test
    fun aBotsMiniAppOpensByItsNameOrByItsId() {
        assertEquals(
            MaxLink.WebApp("https://max.ru/shop_bot", null, "promo 1"),
            MaxLink.parse("https://max.ru/shop_bot?startapp=promo%201&utm=x"),
        )
        assertEquals(MaxLink.WebApp("https://max.ru/shop_bot", null, null), MaxLink.parse("max.ru/shop_bot?startApp="))
        assertEquals(
            MaxLink.WebApp(null, 77L, null, 42L, "settings"),
            MaxLink.parse("komet://:webapp:root?bot_id=77&entry_point=settings&chat_id=42"),
        )
        assertEquals(
            MaxLink.WebApp(null, 77L, "a&b", entryPoint = "settings"),
            MaxLink.parse("max://:webapp:root?bot_id=77&entry_point=settings&start_param=a%26b"),
        )
        assertEquals(
            MaxLink.WebApp(null, 77L, "app", entryPoint = "menu"),
            MaxLink.parse("https://max.ru/:settings/webapp?bot_id=77&startapp=app&entry_point=menu"),
        )
        assertEquals(MaxLink.WebApp(null, 77L, null), MaxLink.parse("https://max.ru/:settings/webapp?bot_id=77"))
        assertNull(MaxLink.parse("https://max.ru/:settings/webapp?bot_id=x"))
    }

    @Test
    fun aGosuslugiReturnTakesPriorityOverAUserOrMiniAppLink() {
        assertTrue(MaxLink.parse("https://max.ru/?uid=7&externalCallback=1") is MaxLink.Callback)
        assertTrue(MaxLink.parse("max://:webapp:root?bot_id=42&externalCallback=1") is MaxLink.Callback)
    }

    @Test
    fun aPostIdMayBeWrittenAsTheTokenTheAppsShare() {
        val link = MaxLink.parse("https://max.ru/news/AZm6_1JIftI") as Content
        assertEquals(115328871234567890L, link.messageId)
        assertEquals("https://max.ru/news", link.baseUrl)
        assertNull(MaxLink.parse("https://max.ru/news/AZm6_1JIft"))
    }

    @Test
    fun aBotIsStartedWithTheDecodedStartParameter() {
        val link = MaxLink.parse("https://max.ru/some_bot?start=ref%20abc") as Content
        assertEquals(Kind.Public, link.kind)
        assertEquals("ref abc", link.startPayload)
        assertEquals("https://max.ru/some_bot?start=ref%20abc", link.lookup)
        assertNull((MaxLink.parse("https://max.ru/some_bot?start=") as Content).startPayload)
    }

    @Test
    fun aCopiedPostLinkReadsBackToTheSamePost() {
        val url = MaxLink.messageUrl(-42, 115328871234567890L, "https://max.ru/news/")
        assertEquals("https://max.ru/news/AZm6_1JIftI", url)
        assertEquals(115328871234567890L, (MaxLink.parse(url!!) as Content).messageId)
        val private = MaxLink.messageUrl(-42, 7, null)
        assertEquals("https://max.ru/c/-42/AAAAAAAAAAc", private)
        assertEquals(7L, (MaxLink.parse(private!!) as Content).messageId)
    }

    @Test
    fun aWebSignInsQrIsSentAsItCameAndTheScannerOpens() {
        val qr = "https://max.ru/:auth/AbC-123_xyz?v=2"
        assertEquals(MaxLink.Auth(qr), MaxLink.parse(qr))
        assertEquals(MaxLink.Auth(qr), MaxLink.parse("  $qr "))
        assertEquals(MaxLink.Auth("https://max.ru/:auth/tok"), MaxLink.parse("max.ru/:auth/tok"))
        assertEquals(MaxLink.Auth("https://max.ru/:auth/tok"), MaxLink.parse("komet://:auth/tok"))
        assertEquals(MaxLink.QrScanner, MaxLink.parse("https://max.ru/:qr-scanner"))
        assertNull(MaxLink.parse("https://example.com/:auth/tok"))
    }
}
