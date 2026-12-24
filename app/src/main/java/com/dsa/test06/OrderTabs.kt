package com.dsa.test06

object OrderTabs {
    val channels = listOf("온라인", "오프라인")

    /**
     * 온라인/오프라인 탭을 찾아 누른다.
     * 신세계처럼 탭 문구가 "오프라인 면세품", "오프라인 주문현황"이거나
     * 탭이 nav 안에 있거나, 링크 href/onclick에만 offline 표시가 있는
     * 화면도 잡는다. 마이픽 안내 카드는 탭으로 오인하지 않는다.
     * 반환 JSON: {found, tabs, text, href, url}
     */
    fun clickTabJs(channel: String): String = """(function(){try{
function norm(t){return (t||'').replace(/\s+/g,' ').trim();}
function vis(e){if(!e)return false;var s=getComputedStyle(e);if(s.display==='none'||s.visibility==='hidden')return false;var r=e.getBoundingClientRect();return r.width>=8&&r.height>=8;}
function chOf(t){
  var s=t.replace(/\s+/g,'');
  if(/SSGDF|마이픽|MYPICK/i.test(s))return '';
  var suf='(주문내역|구매내역|쇼핑내역|주문조회|구매조회|내역조회|주문현황|구매현황|면세품|주문|구매|내역|현황|조회|상품)?(보기)?\(?\d*건?\)?';
  if(new RegExp('^(온라인|인터넷면세점|온라인몰|온라인점|인터넷점|모바일)'+suf+'$').test(s))return '온라인';
  if(new RegExp('^(오프라인|시내점|공항점|매장구매|현장구매|오프라인몰|오프라인점|매장)'+suf+'$').test(s))return '오프라인';
  if(s.length<=20&&/오프라인/.test(s)&&/(주문|구매|면세품|내역|현황)/.test(s))return '오프라인';
  if(s.length<=20&&/온라인/.test(s)&&/(주문|구매|면세품|내역|현황)/.test(s))return '온라인';
  return '';
}
function attrCh(e){
  if(!e.getAttribute)return '';
  var a=((e.getAttribute('data-channel')||'')+' '+(e.getAttribute('data-type')||'')+' '+
    (e.getAttribute('data-tab')||'')+' '+(e.getAttribute('data-value')||'')+' '+
    (e.id||'')+' '+((e.className||'').toString())+' '+(e.getAttribute('onclick')||'')+' '+(e.href||''));
  if(/off[_-]?line|offline|offLine/i.test(a))return '오프라인';
  if(/on[_-]?line|online|onLine/i.test(a))return '온라인';
  return '';
}
var want='""" + channel + """',els=document.querySelectorAll('a,button,li,span,div,label,[role=tab]'),best=null,bs=-1,fd={},bt='';
for(var i=0;i<els.length;i++){
  var e=els[i];if(e.closest&&e.closest('footer'))continue;
  var t=norm(e.innerText||e.textContent||'');if(t.length>30)continue;
  var c=chOf(t);
  if(!c&&t.length<=30)c=attrCh(e);
  if(!c)continue;fd[c]=1;if(c!==want)continue;
  var sc=0;
  if(vis(e))sc+=10;
  var p=e.parentElement;
  for(var d=0;d<4&&p;d++){var pt=norm(p.innerText||p.textContent||'');if(pt.indexOf('온라인')>=0&&pt.indexOf('오프라인')>=0&&pt.length<200){sc+=18;break;}p=p.parentElement;}
  if(e.getAttribute&&e.getAttribute('role')==='tab')sc+=8;
  if(/tab/i.test((e.className||'').toString()))sc+=6;
  if(e.tagName==='A'||e.tagName==='BUTTON'||e.tagName==='LI')sc+=5;
  if(t===want)sc+=3;
  if(e.closest&&e.closest('header,nav'))sc-=4;
  if(sc>bs){bs=sc;best=e;bt=t;}
}
if(!best)return JSON.stringify({found:false,tabs:Object.keys(fd),text:'',href:'',url:location.href});
try{best.scrollIntoView({block:'center'});}catch(_){}
var tg=(best.tagName==='A'||best.tagName==='BUTTON')?best:(best.closest&&best.closest('a,button,[role=tab]'))||best;
var href=(tg.href||best.href||'');
try{tg.dispatchEvent(new MouseEvent('mousedown',{bubbles:true,cancelable:true,view:window}));}catch(_){}
try{tg.dispatchEvent(new MouseEvent('mouseup',{bubbles:true,cancelable:true,view:window}));}catch(_){}
try{tg.dispatchEvent(new MouseEvent('click',{bubbles:true,cancelable:true,view:window}));}catch(_){}
try{tg.click();}catch(_){}
if(tg!==best){try{best.click();}catch(_){}}
return JSON.stringify({found:true,tabs:Object.keys(fd),text:bt,href:href,url:location.href});
}catch(e){return JSON.stringify({found:false,tabs:[],text:'',href:'',url:location.href});}})()"""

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
},700);}
return JSON.stringify({clicked:pk});
}catch(e){return JSON.stringify({clicked:''});}})()"""

    /**
     * 현재 화면을 카드 단위로 읽는다.
     * 오프라인 패널이 DOM에 숨은 채 들어 있는 화면이 있어 innerText가
     * 비면 textContent로도 읽는다. 진단용 url/cardCount/sample도 돌려준다.
     */
    fun readPageJs(): String = """(function(){try{
function cl(t){return (t||'').replace(/[ \t]+/g,' ').trim();}
function etext(e){var t=e.innerText||'';if(cl(t).length<8)t=e.textContent||'';return t;}
function junk(t){
  var prices=t.match(/(?:US\$|USD|\$)\s*([0-9][0-9,.]*)/g)||[];
  var onlyOne=prices.length>0&&prices.every(function(p){return parseFloat(p.replace(/[^0-9.]/g,''))<=1;});
  var hasReal=prices.some(function(p){return parseFloat(p.replace(/[^0-9.]/g,''))>1;});
  if(/SSGDF\s*서비스|마이픽|MYPICK/i.test(t))return onlyOne||(prices.length===0&&t.length<400);
  if(/출석체크|등급\s*혜택|멤버십\s*혜택|쿠폰\s*다운|이벤트\s*안내|이용약관/i.test(t))return t.length<350&&!hasReal;
  return false;
}
function chr(e){return e&&e.closest&&!!e.closest('header,footer,[class*="gnb"],[class*="footer"],[class*="banner"],[class*="quick"]');}
var pr=/(?:US\$|USD|\$)\s*[0-9]|[0-9][0-9,.]*\s*USD|[0-9,]{3,}\s*원/i;
var mr=/주문번호|주문일|출국일|인도장|수령일|수령장소|교환권|항공편|편명|면세품/;
var cards=[],seen={},all=document.querySelectorAll('li,article,tr,div,section');
for(var i=0;i<all.length&&cards.length<250;i++){
  var e=all[i];if(chr(e))continue;var t=cl(etext(e));
  if(t.length<12||t.length>2000||junk(t))continue;
  var hasPrice=pr.test(t),hasMeta=mr.test(t);
  if(!hasPrice&&!hasMeta)continue;
  var img=null,ims=e.querySelectorAll('img');
  for(var k=0;k<ims.length;k++){var sr=ims[k].currentSrc||ims[k].getAttribute('src')||ims[k].getAttribute('data-src')||ims[k].getAttribute('data-original')||'';
    if(sr&&!/icon|logo|badge|btn|arrow|blank|spacer/i.test(sr)&&(ims[k].naturalWidth||2)!==1){img=ims[k];break;}}
  var alt=img?cl(img.alt||img.title||''):'';
  var isrc=img?(img.currentSrc||img.getAttribute('src')||img.getAttribute('data-src')||img.getAttribute('data-original')||''):'';
  var ne=e.querySelector('[class*="prd_name"],[class*="prdName"],[class*="goods_name"],[class*="goodsName"],[class*="item_name"],[class*="prd_tit"],a[title]');
  var nm=(ne?cl(ne.getAttribute('title')||ne.innerText||ne.textContent||''):'')||alt;
  var rt=etext(e),ls=rt.split('\n').map(cl).filter(Boolean);
  if(ls.length<2)ls=t.split(/\s{2,}|(?=주문번호)|(?=출국일)|(?=\$)/).map(cl).filter(Boolean);
  if(!img&&!nm&&ls.length<3)continue;
  if(!hasPrice&&!img&&!nm)continue;
  if(!hasPrice&&ls.length<3)continue;
  if((rt.replace(pr,'').match(/[가-힣a-zA-Z]/g)||[]).length<5)continue;
  var key=t.slice(0,180);if(seen[key])continue;seen[key]=1;
  var meta='',p=e.parentElement;
  for(var d=0;d<4&&p;d++){var pt=etext(p);if(pt.length>2800)break;
    if(mr.test(pt)){var ml=pt.split('\n').map(cl).filter(function(x){
      return mr.test(x)||/20\d{2}[-./년]\s*\d{1,2}[-./월]\s*\d{1,2}/.test(x)||/수령\s*완료|인도\s*완료|교환\s*완료|취소\s*완료|주문\s*취소|인도\s*준비|교환권/.test(x)||/\b[A-Z]{2}\d{3,4}\b/.test(x);
    }).slice(0,10);if(ml.length){meta=ml.join(' | ');break;}}p=p.parentElement;}
  cards.push({name:nm,img:isrc,meta:meta,text:rt.slice(0,1700),hi:!!img});
}
cards=cards.filter(function(c,i){for(var j=0;j<cards.length;j++){var o=cards[j];
  if(i!==j&&o.text.length<c.text.length&&c.text.indexOf(o.text.slice(0,100))>=0&&(o.hi||(o.name&&o.name.length>=4)))return false;}return true;}).slice(0,60);
var me=document.querySelector('main,#container,#content,.container,.content')||document.body;
var full=me?(me.innerText||''):'';
var hidden=document.body?(document.body.textContent||''):'';
var combined=full;
if(hidden.length>full.length+200)combined=full+'\n'+hidden.slice(0,60000);
return JSON.stringify({url:location.href,title:document.title||'',cardCount:cards.length,
  textLen:combined.length,sample:combined.replace(/\s+/g,' ').slice(0,220),cards:cards,text:combined.slice(0,60000)});
}catch(e){return JSON.stringify({url:location.href,title:'',cardCount:0,textLen:0,sample:'',cards:[],text:''});}})()"""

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
