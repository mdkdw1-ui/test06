#!/usr/bin/env bash
set -e

cat << 'EOF' > app/src/main/java/com/dsa/test06/Purchase.kt
package com.dsa.test06

import org.json.JSONObject
import java.time.LocalDate
import java.time.temporal.ChronoUnit

data class Purchase(
    var id: String = "",
    var name: String = "",
    var brand: String = "",
    var option: String = "",
    var store: String = "",
    var channel: String = "",
    var orderNo: String = "",
    var quantity: Int = 1,
    var priceUsd: Double = 0.0,
    var listPriceUsd: Double = 0.0,
    var priceKrw: Double = 0.0,
    var pickupDate: String = "",
    var flightNo: String = "",
    var location: String = "",
    var status: String = "",
    var memo: String = "",
    var purchaseDate: String = "",
    var person: String = "",
    var departureTime: String = "",
    var imageUrl: String = ""
) {
    fun isReceived(): Boolean {
        val st = status.replace(" ", "")
        if (st.contains("미수령") || st.contains("미인도") || st.contains("수령전") ||
            st.contains("수령예정") || st.contains("수령대기") ||
            st.contains("인도예정") || st.contains("인도대기") || st.contains("인도준비")) return false
        return st.contains("수령완료") || st.contains("인도완료") || st.contains("교환완료") ||
            st.contains("배송완료") || st.contains("출국완료") ||
            st.contains("취소완료") || st.contains("주문취소") || st.contains("반품완료") ||
            st.contains("결제취소") || st.contains("환불완료") || st == "수령" || st == "인도"
    }

    fun daysUntilPickup(): Long? = try {
        if (pickupDate.isBlank()) null
        else ChronoUnit.DAYS.between(LocalDate.now(), LocalDate.parse(pickupDate.trim()))
    } catch (e: Exception) { null }

    fun detailLabel(): String {
        val parts = mutableListOf<String>()
        if (channel.isNotBlank()) parts.add(channel)
        if (brand.isNotBlank()) parts.add(brand)
        parts.add(name.ifBlank { "(상품명 없음)" })
        if (option.isNotBlank()) parts.add(option)
        if (priceUsd > 0) {
            var p = "$" + trimNum(priceUsd)
            if (listPriceUsd > priceUsd) p += " (정가 $" + trimNum(listPriceUsd) + ")"
            parts.add(p)
        }
        if (priceKrw > 0) parts.add("₩" + "%,d".format(priceKrw.toLong()))
        if (quantity > 1) parts.add("수량 " + quantity)
        if (status.isNotBlank()) parts.add(status)
        return parts.joinToString(" · ")
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("name", name); put("brand", brand); put("option", option)
        put("store", store); put("channel", channel); put("orderNo", orderNo)
        put("quantity", quantity); put("priceUsd", priceUsd); put("listPriceUsd", listPriceUsd)
        put("priceKrw", priceKrw); put("pickupDate", pickupDate); put("flightNo", flightNo)
        put("location", location); put("status", status); put("memo", memo)
        put("purchaseDate", purchaseDate); put("person", person)
        put("departureTime", departureTime); put("imageUrl", imageUrl)
    }

    companion object {
        fun trimNum(v: Double): String =
            if (v == v.toLong().toDouble()) "%,d".format(v.toLong()) else "%,.2f".format(v)

        fun fromJson(o: JSONObject) = Purchase(
            o.optString("id"), o.optString("name"), o.optString("brand"), o.optString("option"),
            o.optString("store"), o.optString("channel"), o.optString("orderNo"),
            o.optInt("quantity", 1), o.optDouble("priceUsd", 0.0), o.optDouble("listPriceUsd", 0.0),
            o.optDouble("priceKrw", 0.0), o.optString("pickupDate"), o.optString("flightNo"),
            o.optString("location"), o.optString("status"), o.optString("memo"),
            o.optString("purchaseDate"), o.optString("person"),
            o.optString("departureTime"), o.optString("imageUrl")
        )
    }
}
EOF

cat << 'EOF' > app/src/main/java/com/dsa/test06/OrderTabs.kt
package com.dsa.test06

object OrderTabs {
    val channels = listOf("온라인", "오프라인")

    fun clickTabJs(channel: String): String = """(function(){try{
function norm(t){return (t||'').replace(/\s+/g,' ').trim();}
function vis(e){if(!e)return false;var s=getComputedStyle(e);if(s.display==='none'||s.visibility==='hidden')return false;var r=e.getBoundingClientRect();return r.width>=16&&r.height>=12;}
function chOf(t){
  if(/SSGDF|마이픽|서비스|카테고리|이벤트|쿠폰/i.test(t))return '';
  if(/^(온라인|인터넷면세점|온라인몰|온라인점)(주문|주문내역|구매)?\s*\(?\d*\s*건?\)?$/.test(t))return '온라인';
  if(/^(오프라인|시내점|공항점|매장구매|오프라인몰|오프라인점)(주문|주문내역|구매)?\s*\(?\d*\s*건?\)?$/.test(t))return '오프라인';
  return '';
}
var want='""" + channel + """',els=document.querySelectorAll('a,button,li,span,div,[role=tab]'),best=null,bs=-1,fd={};
for(var i=0;i<els.length;i++){
  var e=els[i];if(e.closest&&e.closest('header,nav,footer'))continue;if(!vis(e))continue;
  var t=norm(e.innerText||e.textContent||'');if(!t||t.length>22)continue;
  var c=chOf(t);if(!c)continue;fd[c]=1;if(c!==want)continue;
  var sc=0,p=e.parentElement;
  for(var d=0;d<4&&p;d++){var pt=norm(p.innerText||'');if(pt.indexOf('온라인')>=0&&pt.indexOf('오프라인')>=0&&pt.length<140){sc+=18;break;}p=p.parentElement;}
  if(e.getAttribute&&e.getAttribute('role')==='tab')sc+=8;
  if(/tab/i.test((e.className||'').toString()))sc+=6;
  if(e.tagName==='A'||e.tagName==='BUTTON'||e.tagName==='LI')sc+=5;
  if(t===want)sc+=3;
  if(sc>bs){bs=sc;best=e;}
}
if(!best)return JSON.stringify({found:false,tabs:Object.keys(fd)});
best.scrollIntoView({block:'center'});
var tg=(best.tagName==='A'||best.tagName==='BUTTON')?best:(best.closest&&best.closest('a,button,[role=tab]'))||best;
tg.dispatchEvent(new MouseEvent('click',{bubbles:true,cancelable:true,view:window}));tg.click();
return JSON.stringify({found:true,tabs:Object.keys(fd)});
}catch(e){return JSON.stringify({found:false,tabs:[]});}})()"""

    fun expandPeriodJs(): String = """(function(){try{
function norm(t){return (t||'').replace(/\s+/g,' ').trim();}
function vis(e){if(!e)return false;var s=getComputedStyle(e);if(s.display==='none'||s.visibility==='hidden')return false;var r=e.getBoundingClientRect();return r.width>=10&&r.height>=10;}
var ws=['1년','6개월','3개월'],els=document.querySelectorAll('a,button,label,li,[role=tab]'),pk='';
for(var w=0;w<ws.length&&!pk;w++){for(var i=0;i<els.length;i++){
  var e=els[i];if(e.closest&&e.closest('header,nav,footer'))continue;if(!vis(e))continue;
  var t=norm(e.innerText||e.textContent||'');
  if(t===ws[w]||t==='최근 '+ws[w]||t===ws[w]+' 이내'){e.click();pk=t;break;}
}}
if(pk){setTimeout(function(){
  var bs=document.querySelectorAll('button,a,input[type=button],input[type=submit]');
  for(var j=0;j<bs.length;j++){var b=bs[j];if(b.closest&&b.closest('header,nav,footer'))continue;if(!vis(b))continue;
  var bt=norm(b.innerText||b.value||'');if(bt==='조회'||bt==='검색'||bt==='조회하기'){b.click();break;}}
},250);}
return JSON.stringify({clicked:pk});
}catch(e){return JSON.stringify({clicked:''});}})()"""

    fun readPageJs(): String = """(function(){try{
function cl(t){return (t||'').replace(/[ \t]+/g,' ').trim();}
function junk(t){return /SSGDF\s*서비스|마이픽|MYPICK|출석체크|등급\s*혜택|멤버십\s*혜택|쿠폰\s*다운|이벤트\s*안내|이용약관/i.test(t);}
function chr(e){return e&&e.closest&&!!e.closest('header,nav,footer,[class*="gnb"],[class*="lnb"],[class*="footer"],[class*="banner"],[class*="mypick"],[class*="quick"]');}
var pr=/(?:US\$|USD|\$)\s*[0-9]|[0-9][0-9,.]*\s*USD|[0-9,]{3,}\s*원/i;
var mr=/주문번호|주문일|출국일|인도장|수령일|수령장소|교환권|항공편|편명/;
var cards=[],seen={},all=document.querySelectorAll('li,article,tr,div,section');
for(var i=0;i<all.length&&cards.length<250;i++){
  var e=all[i];if(chr(e))continue;var t=cl(e.innerText||'');
  if(t.length<12||t.length>2000||!pr.test(t)||junk(t))continue;
  var img=null,ims=e.querySelectorAll('img');
  for(var k=0;k<ims.length;k++){var sr=ims[k].currentSrc||ims[k].getAttribute('src')||ims[k].getAttribute('data-src')||ims[k].getAttribute('data-original')||'';
    if(sr&&!/icon|logo|badge|btn|arrow|blank|spacer/i.test(sr)&&(ims[k].naturalWidth||2)!==1){img=ims[k];break;}}
  var alt=img?cl(img.alt||img.title||''):'';
  var isrc=img?(img.currentSrc||img.getAttribute('src')||img.getAttribute('data-src')||img.getAttribute('data-original')||''):'';
  var ne=e.querySelector('[class*="prd_name"],[class*="prdName"],[class*="goods_name"],[class*="goodsName"],[class*="item_name"],[class*="prd_tit"],a[title]');
  var nm=(ne?cl(ne.getAttribute('title')||ne.innerText||''):'')||alt;
  var rt=e.innerText||'',ls=rt.split('\n').map(cl).filter(Boolean);
  if(!img&&!nm&&ls.length<3)continue;
  if((rt.replace(pr,'').match(/[가-힣a-zA-Z]/g)||[]).length<5)continue;
  var key=t.slice(0,180);if(seen[key])continue;seen[key]=1;
  var meta='',p=e.parentElement;
  for(var d=0;d<4&&p;d++){var pt=p.innerText||'';if(pt.length>2800)break;
    if(mr.test(pt)){var ml=pt.split('\n').map(cl).filter(function(x){
      return mr.test(x)||/20\d{2}[-./년]\s*\d{1,2}[-./월]\s*\d{1,2}/.test(x)||/수령\s*완료|인도\s*완료|교환\s*완료|취소\s*완료|주문\s*취소|인도\s*준비|교환권/.test(x)||/\b[A-Z]{2}\d{3,4}\b/.test(x);
    }).slice(0,10);if(ml.length){meta=ml.join(' | ');break;}}p=p.parentElement;}
  cards.push({name:nm,img:isrc,meta:meta,text:rt.slice(0,1700),hi:!!img});
}
cards=cards.filter(function(c,i){for(var j=0;j<cards.length;j++){var o=cards[j];
  if(i!==j&&o.text.length<c.text.length&&c.text.indexOf(o.text.slice(0,100))>=0&&(o.hi||(o.name&&o.name.length>=4)))return false;}return true;}).slice(0,60);
var me=document.querySelector('main,#container,#content,.container,.content')||document.body;
var full=me?(me.innerText||''):'';
return JSON.stringify({url:location.href,cardCount:cards.length,sample:full.replace(/\s+/g,' ').slice(0,220),cards:cards,text:full.slice(0,60000)});
}catch(e){return JSON.stringify({url:location.href,cardCount:0,sample:'',cards:[],text:''});}})()"""

    fun mergeCollected(collected: MutableList<Purchase>, items: List<Purchase>) {
        for (it in items) {
            if (ImportParser.isJunkItem(it)) continue
            val idx = collected.indexOfFirst { e ->
                e.name == it.name && e.priceUsd == it.priceUsd && e.priceKrw == it.priceKrw &&
                    (e.orderNo.isBlank() || it.orderNo.isBlank() || e.orderNo == it.orderNo)
            }
            if (idx < 0) collected.add(it)
            else if (collected[idx].channel != "오프라인" && it.channel == "오프라인") collected[idx] = it
        }
    }
}
EOF
echo "update01 완료!"
