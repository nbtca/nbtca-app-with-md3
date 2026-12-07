package space.nbtca.app.core.card

import kotlinx.coroutines.runBlocking
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import space.nbtca.app.core.data.DiskCache
import java.io.IOException

class CardPageCacheTest {
    @get:Rule val directory = TemporaryFolder()

    private var session: String? = "alice"
    private var time = 1_000_000L
    private var requests = 0
    private var response: (String, Map<String, String>?) -> Document = { path, _ -> profile("卡片", path) }

    @Test fun reusesFreshPageAfterRestartAndBypassesItOnManualRefresh() = runBlocking {
        repository().load("/me")
        val reopened = repository()
        response = { path, _ -> profile("新版卡片", path) }

        val cached = reopened.load("/me")
        assertEquals("卡片", cached.document.selectFirst(".card")?.text())
        assertEquals(CardClient.ORIGIN + "/me", cached.document.location())
        assertEquals(1, requests)

        val refreshed = reopened.load("/me", forceRefresh = true)
        assertEquals("新版卡片", refreshed.document.selectFirst(".card")?.text())
        assertEquals(2, requests)
    }

    @Test fun previewsExpiredPageAndFallsBackOnNetworkFailure() = runBlocking {
        val repo = repository()
        repo.load("/me")
        time += 5 * 60_000L + 1
        response = { _, _ -> throw IOException("offline") }
        var preview: Document? = null

        val fallback = repo.load("/me") { preview = it }
        assertEquals(2, requests)
        assertSame(preview, fallback.document)
        assertTrue(fallback.usingCachedCopy)

        time += 7 * 24 * 60 * 60_000L
        assertTrue(runCatching { repo.load("/me") }.exceptionOrNull() is IOException)
    }

    @Test fun clearsCacheOnAuthorizationFailureOrSessionChange() = runBlocking {
        val repo = repository()
        repo.load("/me")
        response = { _, _ -> throw CardLoginRequired() }
        assertTrue(runCatching { repo.load("/me", forceRefresh = true) }.exceptionOrNull() is CardLoginRequired)
        response = { _, _ -> throw IOException("offline") }
        assertTrue(runCatching { repository().load("/me") }.exceptionOrNull() is IOException)

        response = { path, _ -> profile("卡片", path) }
        repo.load("/me")
        session = "bob"
        response = { _, _ -> throw IOException("offline") }
        assertTrue(runCatching { repository().load("/me") }.exceptionOrNull() is IOException)
        session = "alice"
        assertTrue(runCatching { repository().load("/me") }.exceptionOrNull() is IOException)
    }

    @Test fun migratesExistingPagesAndReusesThemWhenUnrelatedCookiesChange() = runBlocking {
        val oldCookies = "CF_Authorization=alice; preference=old"
        val identity = requireNotNull(CardCacheSession.fromCookies(oldCookies))
        val legacy = DiskCache(directory.newFolder())
        session = identity.legacyKey
        repository(cache = legacy).load("/me")

        val updated = requireNotNull(CardCacheSession.fromCookies("CF_Authorization=alice; preference=new"))
        assertEquals(identity.key, updated.key)
        assertNotEquals(identity.legacyKey, updated.legacyKey)
        val migrated = repository(identity = { identity }, legacy = legacy).load("/me")
        assertEquals("卡片", migrated.document.selectFirst(".card")?.text())
        assertEquals(1, requests)

        response = { _, _ -> throw IOException("offline") }
        val reopened = repository(identity = { updated }, legacy = legacy)
        assertTrue(reopened.load("/me", forceRefresh = true).usingCachedCopy)
        val other = requireNotNull(CardCacheSession.fromCookies("CF_Authorization=bob; preference=new"))
        assertTrue(runCatching { repository(identity = { other }).load("/me") }.exceptionOrNull() is IOException)
        assertNull(CardCacheSession.fromCookies("preference=new"))
    }

    @Test fun retainsLegacyPagesWhenMigrationCannotWriteAndRetriesOnRestart() = runBlocking {
        val identity = CardCacheSession("alice", "legacy-alice")
        val legacyDirectory = directory.newFolder()
        val legacy = DiskCache(legacyDirectory)
        session = identity.legacyKey
        repository(cache = legacy).load("/me")
        response = { _, _ -> throw IOException("offline") }

        val blockedCache = DiskCache(directory.newFile())
        val migration = repository(cache = blockedCache, identity = { identity }, legacy = legacy)
        assertTrue(migration.load("/me", forceRefresh = true).usingCachedCopy)
        assertTrue(legacyDirectory.listFiles().orEmpty().isNotEmpty())

        val healthyCache = DiskCache(directory.newFolder())
        val reopened = repository(cache = healthyCache, identity = { identity }, legacy = legacy)
        assertTrue(reopened.load("/me", forceRefresh = true).usingCachedCopy)
        assertTrue(legacyDirectory.listFiles().orEmpty().isEmpty())
        assertTrue(repository(cache = healthyCache, identity = { identity }).load("/me", forceRefresh = true).usingCachedCopy)
    }

    @Test fun reloadsProfileAfterUploadsAndInvalidatesMemberWall() = runBlocking {
        var updated = false
        response = { path, fields ->
            when {
                path == "/members" -> Jsoup.parse("""
                    <main><ul data-pluck><li><a class="card thumb" href="/members/fixture">$updated</a></li></ul></main>
                """.trimIndent())
                fields != null -> profile("已提交", path).also { it.body().append("<p class=notice>已保存</p>") }
                else -> profile(if (updated) "保存后" else "保存前", path)
            }
        }
        val repo = repository()
        repo.load("/me")
        repo.load("/members")
        val saved = repo.saveProfile(mapOf("motto" to "新签名")) { updated = true }

        assertEquals("保存后", saved.selectFirst(".card")?.text())
        assertEquals("保存后", repo.load("/me").document.selectFirst(".card")?.text())
        assertEquals("true", repo.load("/members").document.selectFirst("li")?.text())
        assertEquals(6, requests)
    }

    @Test fun blocksNativeSaveAndUploadIfBadgeWasPairedSinceOpeningEditor() = runBlocking {
        val repo = repository()
        repo.load("/me")
        var writes = 0
        var uploaded = false
        response = { path, fields ->
            if (fields != null) writes++
            profile("已绑定", path).also { it.body().append("<section data-badges></section>") }
        }
        val failure = runCatching {
            repo.saveProfile(mapOf("motto" to "新签名")) { uploaded = true }
        }.exceptionOrNull()
        assertTrue(failure is CardBadgeWebEditRequired)
        assertEquals(0, writes)
        assertFalse(uploaded)
        assertEquals(2, requests)
    }

    @Test fun fetchesTicketDetailsLiveAndInvalidatesEventListOnClaim() = runBlocking {
        val repo = repository()
        response = { path, _ ->
            if (path == "/e") Jsoup.parse("<main><h1>活动</h1></main>")
            else Jsoup.parse("<div class=info><h1>活动</h1></div><div class='pass-card full' data-state=valid data-ticket></div>")
        }
        repo.load("/e")
        repo.load("/e/fixture")
        repo.load("/e/fixture")
        repo.claim("/e/fixture", emptyMap())
        repo.load("/e")
        assertEquals(5, requests)

        response = { _, _ -> throw IOException("offline") }
        assertTrue(runCatching { repo.load("/e/fixture") }.exceptionOrNull() is IOException)
    }

    @Test fun refreshesGuestWalletAfterClaimAndNeverReusesItAcrossAccounts() = runBlocking {
        var claimed = false
        response = { path, fields ->
            if (path == "/me") {
                val ticket = if (claimed) "<li><a class='pass-card thumb' href='/e/fixture'></a></li>" else ""
                Jsoup.parse("""
                    <header class='wrap guest'><h1>我的票夹</h1></header>
                    <section class='wrap passes'>
                      <section class='shelf'><header><h2>票夹</h2></header><ul>$ticket</ul></section>
                    </section>
                """.trimIndent())
            } else {
                if (fields != null) claimed = true
                Jsoup.parse("<div class='info'><h1>活动</h1></div><div class='pass-card full' data-state='valid'></div>")
            }
        }
        fun wallet(document: Document) = CardHome.parse(document) as CardHome.Guest
        val repo = repository()
        assertTrue(wallet(repo.load("/me").document).shelves.single().tickets.isEmpty())
        repo.claim("/e/fixture", emptyMap())
        assertEquals("/e/fixture", wallet(repo.load("/me").document).shelves.single().tickets.single().eventPath)
        assertEquals(3, requests)
        assertEquals("/e/fixture", wallet(repository().load("/me").document).shelves.single().tickets.single().eventPath)
        assertEquals(3, requests)

        session = "bob"
        response = { _, _ -> throw IOException("offline") }
        assertTrue(runCatching { repo.load("/me") }.exceptionOrNull() is IOException)
    }

    private fun repository(
        cache: DiskCache = DiskCache(directory.root),
        identity: suspend () -> CardCacheSession? = { session?.let { CardCacheSession(it) } },
        legacy: DiskCache? = null
    ) = CardRepository(cache, identity, { path, fields ->
        requests++
        response(path, fields)
    }, { time }, legacy)

    private fun profile(text: String, path: String): Document =
        Jsoup.parse("<article class='card full'>$text</article>", CardClient.ORIGIN + path)
}
