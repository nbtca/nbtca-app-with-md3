package space.nbtca.app.core.card

import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test

class MemberCardDataTest {
    @Test fun readsOnlyTheOfficialMemberWall() {
        val doc = Jsoup.parse("""
            <nav><a class="card thumb" href="/members/outside">站点导航</a></nav>
            <main class="wrap">
              <header><h1 class="title reveal">社员墙</h1></header>
              <ul data-pluck>
                <li class="rise"><a class="card thumb" href="/members/fixture" data-card="thumb">
                  <div class="subject"><img src="/media/members/fixture/portrait.thumb.png"></div>
                  <p class="name">例子</p>
                </a></li>
              </ul>
            </main>
        """.trimIndent())

        CardRepository.validatePage("/members", doc)
        val member = requireNotNull(MemberCardData.parseWall(doc)).single()
        assertEquals("例子", member.name)
        assertEquals("/members/fixture", member.path)
        assertEquals("/media/members/fixture/portrait.thumb.png", member.portrait)
    }

    @Test fun distinguishesAnEmptyWallFromUnexpectedMarkup() {
        val empty = Jsoup.parse("<main><ul data-pluck></ul></main>")
        val unrelated = Jsoup.parse("<main><ul><li>其他列表</li></ul></main>")
        val malformed = Jsoup.parse("<main><ul data-pluck><li><a class='card thumb' href='/e/fixture'>其他卡片</a></li></ul></main>")

        assertEquals(emptyList<MemberCardData>(), MemberCardData.parseWall(empty))
        assertEquals(null, MemberCardData.parseWall(unrelated))
        assertEquals(null, MemberCardData.parseWall(malformed))
    }
    @Test fun keepsBackgroundWithoutPortraitAndReadsCardWord() {
        val html = """<div class="card full" style="--hue: 248; --fit: 20px">
            <div class="sky"><img src="/media/members/test/background.png"></div>
            <span class="word">YUNCI</span><div class="subject"><span class="ring"></span></div>
            <header class="topline">NBTCA <span>Since 2025</span></header>
            <p class="name">Yuna Celisse</p><p class="sub">开发部 · 部长</p>
            <div class="back"><dl><div><dt>代号</dt><dd>yunacelisse</dd></div><div><dt>入会</dt><dd>2025</dd></div>
            <div><dt>GitHub</dt><dd>@Yuna-Celisse</dd></div></dl><p class="motto">Vibe</p></div></div>"""
        val data = MemberCardData.parse(Jsoup.parse(html).selectFirst(".card")!!)
        assertEquals("/media/members/test/background.png",data.background)
        assertNull(data.portrait)
        assertEquals("YUNCI",data.word)
        assertEquals("yunacelisse",data.alias)
        assertEquals(248f,data.hue)
        assertEquals("开发部",data.section)
        assertEquals("部长",data.role)
        assertEquals("Yuna-Celisse",data.github)
    }
    @Test fun thumbnailKeepsBothImageLayersAndMembershipYear() {
        val html="""<a class="card thumb" href="/members/member"><div class="sky"><img src="/media/members/member/bg.thumb.png"></div>
            <div class="subject"><img src="/media/members/member/portrait.thumb.png"></div><span class="word">HELLO</span>
            <div class="topline">NBTCA <span>Since 2024</span></div><p class="name">Name</p><p class="sub">技术部 · 社员</p></a>"""
        val data=MemberCardData.parse(Jsoup.parse(html).selectFirst(".card")!!)
        assertEquals("2024",data.joined)
        assertEquals("/members/member",data.path)
        assertNotEquals(data.background,data.portrait)
        assertEquals("/media/members/member/portrait.thumb.png",data.portrait)
    }
}
