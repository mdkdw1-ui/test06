package com.dsa.test06

/**
 * 주문내역 화면의 온라인/오프라인 탭을 찾아 눌러주는 공용 JS.
 *
 * 신세계면세점처럼 온라인 탭이 먼저 열리는 화면은 온라인 건이 없어도
 * 오프라인 탭에 실제 구매가 많은 경우가 있다. 수집은 두 탭을 모두
 * 눌러 각각 읽고, 구분은 탭 기준으로 정한다.
 *
 * 탭 후보는 문구가 짧고 정확히 "온라인"/"오프라인"(+주문/건수 표기)인
 * 요소만 본다. 상품 카드 안의 "오프라인 SSGDF서비스" 같은 라벨은
 * 문구가 길어 탭으로 오인하지 않는다. 부모 영역에 온라인과 오프라인이
 * 함께 있는 요소를 탭 바로 보고 우선한다.
 */
object OrderTabs {

    val channels = listOf("온라인", "오프라인")

    /** channel 탭을 클릭하고 {found, tabs} JSON을 반환하는 JS. */
    fun clickTabJs(channel: String): String {
        return "(function(){try{" +
            "function norm(t){return (t||'').replace(/\\s+/g,' ').trim();}" +
            "function chanOf(t){" +
            "if(/^(온라인|인터넷면세점|온라인몰)(주문|주문내역)?\\s*(\\(\\d+건?\\))?$/.test(t))return '온라인';" +
            "if(/^(오프라인|시내점|매장구매|오프라인몰)(주문|주문내역|구매)?\\s*(\\(\\d+건?\\))?$/.test(t))return '오프라인';" +
            "return '';}" +
            "var els=document.querySelectorAll('a,button,li,span,div,[role=tab]');" +
            "var best=null,bestScore=-1;var found={};" +
            "for(var i=0;i<els.length;i++){var e=els[i];" +
            "var t=norm(e.innerText||e.textContent||'');" +
            "if(!t||t.length>14)continue;" +
            "var ch=chanOf(t);if(!ch)continue;" +
            "var r=e.getBoundingClientRect();" +
            "if(r.width<10||r.height<8)continue;" +
            "found[ch]=1;" +
            "if(ch!=='" + channel + "')continue;" +
            "var score=0;" +
            "var p=e.parentElement;" +
            "for(var d=0;d<3&&p;d++){var pt=norm(p.innerText||'');" +
            "if(pt.indexOf('온라인')>=0&&pt.indexOf('오프라인')>=0&&pt.length<80){score+=10;break;}" +
            "p=p.parentElement;}" +
            "if(e.getAttribute&&e.getAttribute('role')==='tab')score+=5;" +
            "var cls=(e.className&&e.className.toString)?e.className.toString():'';" +
            "if(/tab/i.test(cls))score+=5;" +
            "if(e.tagName==='A'||e.tagName==='BUTTON')score+=3;" +
            "if(score>bestScore){bestScore=score;best=e;}}" +
            "var tabs=Object.keys(found);" +
            "if(!best)return JSON.stringify({found:false,tabs:tabs});" +
            "best.scrollIntoView({block:'center'});" +
            "var target=best;" +
            "if(target.tagName!=='A'&&target.tagName!=='BUTTON'){" +
            "var up=target.closest?target.closest('a,button'):null;" +
            "if(up)target=up;}" +
            "target.click();" +
            "return JSON.stringify({found:true,tabs:tabs});" +
            "}catch(e){return JSON.stringify({found:false,tabs:[]});}})()"
    }

    /**
     * 탭별로 모은 건을 합친다. 같은 건이 두 탭에 모두 나오면
     * 오프라인 쪽을 남긴다(실제 구매는 오프라인이 많은 화면 기준).
     */
    fun mergeCollected(collected: MutableList<Purchase>, items: List<Purchase>) {
        for (it in items) {
            val idx = collected.indexOfFirst { e ->
                e.name == it.name && e.priceUsd == it.priceUsd &&
                    e.priceKrw == it.priceKrw &&
                    (e.orderNo.isBlank() || it.orderNo.isBlank() || e.orderNo == it.orderNo)
            }
            if (idx < 0) {
                collected.add(it)
            } else if (collected[idx].channel != "오프라인" && it.channel == "오프라인") {
                collected[idx] = it
            }
        }
    }
}
