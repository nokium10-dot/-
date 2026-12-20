"use strict";

const crypto = require("crypto");
const { InlineKeyboard } = require("grammy");

function verifyInitData(initData, botToken) {
  if (typeof initData !== "string" || !initData || initData.length > 8192) return null;
  const params = new URLSearchParams(initData);
  const suppliedHash = params.get("hash");
  const authDate = Number(params.get("auth_date"));
  if (!suppliedHash || !/^[a-f0-9]{64}$/i.test(suppliedHash)) return null;
  if (!Number.isFinite(authDate)) return null;
  const now = Math.floor(Date.now() / 1000);
  if (authDate > now + 60 || now - authDate > 86400) return null;

  params.delete("hash");
  const dataCheckString = [...params.entries()]
    .sort(([a], [b]) => a < b ? -1 : a > b ? 1 : 0)
    .map(([key, value]) => key + "=" + value)
    .join("\n");
  const secretKey = crypto.createHmac("sha256", "WebAppData").update(botToken).digest();
  const calculated = crypto.createHmac("sha256", secretKey).update(dataCheckString).digest("hex");
  const left = Buffer.from(calculated, "hex");
  const right = Buffer.from(suppliedHash, "hex");
  if (left.length !== right.length || !crypto.timingSafeEqual(left, right)) return null;

  try {
    const user = JSON.parse(params.get("user") || "null");
    if (!user || !Number.isSafeInteger(Number(user.id))) return null;
    return user;
  } catch (_) {
    return null;
  }
}

function escapeHtml(value) {
  return String(value ?? "").replace(/[&<>"']/g, ch => ({
    "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;"
  })[ch]);
}

module.exports = function registerMiniApp(app, bot, store, cards, rarities) {
  const appUrl = process.env.MINI_APP_URL || "https://ncard-bot.onrender.com/app";

  app.get("/app", (_req, res) => {
    res.set("Cache-Control", "no-store");
    res.type("html").send(`<!doctype html>
<html lang="ru">
<head>
<meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1,viewport-fit=cover">
<meta name="theme-color" content="#101116"><title>NCARD</title>
<script src="https://telegram.org/js/telegram-web-app.js"></script>
<style>
:root{color-scheme:dark;--bg:#101116;--panel:#191b24;--panel2:#222530;--text:#f4f5f8;--muted:#9297a7;--line:#2b2e3a;--accent:#a7f36b;--blue:#8ca8ff}
*{box-sizing:border-box}body{margin:0;background:radial-gradient(ellipse at 80% -10%,#29314a 0,transparent 42%),var(--bg);color:var(--text);font:15px -apple-system,BlinkMacSystemFont,"Segoe UI",sans-serif;min-height:100vh;padding:env(safe-area-inset-top) 16px calc(22px + env(safe-area-inset-bottom))}
button,input{font:inherit}button{cursor:pointer}.wrap{max-width:680px;margin:0 auto}.top{display:flex;align-items:center;justify-content:space-between;padding:18px 2px 22px}.brand{font-size:25px;font-weight:900;letter-spacing:1.5px}.brand span{color:var(--accent)}.avatar{width:42px;height:42px;border-radius:15px;background:var(--panel2);display:grid;place-items:center;font-weight:800;color:var(--accent)}
.hello{color:var(--muted);font-size:13px}.headline{font-size:27px;font-weight:850;margin:5px 0 17px;letter-spacing:-.7px}.hero{background:linear-gradient(135deg,#262d3d,#1b202b 65%,#263528);border:1px solid #3a4351;border-radius:23px;padding:20px;position:relative;overflow:hidden}.hero:after{content:"";position:absolute;width:170px;height:170px;border:1px solid #ffffff12;border-radius:50%;right:-65px;top:-75px;box-shadow:0 0 0 22px #ffffff08,0 0 0 45px #ffffff05}.hero small{color:#c3c9d6}.hero strong{display:block;font-size:30px;margin:8px 0}.hero p{margin:0;color:#c0c6d1;font-size:13px}.primary{border:0;border-radius:14px;background:var(--accent);color:#10140c;font-weight:850;padding:14px 17px;width:100%;margin-top:17px}.stats{display:grid;grid-template-columns:repeat(3,1fr);gap:9px;margin:13px 0}.stat{background:var(--panel);border:1px solid var(--line);border-radius:16px;padding:14px 11px;min-width:0}.stat b{display:block;font-size:19px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}.stat span{font-size:11px;color:var(--muted);display:block;margin-top:5px}.tabs{display:flex;gap:7px;overflow:auto;padding:6px 0 13px;scrollbar-width:none}.tab{border:1px solid var(--line);background:var(--panel);color:var(--muted);padding:10px 14px;border-radius:12px;white-space:nowrap}.tab.active{background:#d9f9b9;color:#15200d;border-color:#d9f9b9;font-weight:800}.section-title{font-size:18px;font-weight:800;margin:15px 0 11px}.search{width:100%;border:1px solid var(--line);border-radius:13px;background:var(--panel);color:var(--text);padding:13px;margin:0 0 11px;outline:none}.list{display:grid;gap:8px}.item{display:flex;align-items:center;gap:12px;background:var(--panel);border:1px solid var(--line);padding:12px;border-radius:15px}.symbol{width:39px;height:39px;border-radius:12px;background:var(--panel2);display:grid;place-items:center;font-weight:900;color:var(--accent);flex:none}.details{min-width:0;flex:1}.details b{display:block;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;font-size:14px}.details span{font-size:12px;color:var(--muted)}.count{font-size:12px;color:var(--accent);font-weight:800;white-space:nowrap}.empty,.loading{padding:25px;text-align:center;color:var(--muted);background:var(--panel);border-radius:16px}.foot{color:var(--muted);font-size:11px;text-align:center;padding:22px 0}.hidden{display:none!important}.error{color:#ff9b9b}
.game-grid{display:grid;grid-template-columns:repeat(3,1fr);gap:8px;margin:12px 0}.game-stat{background:var(--panel);border:1px solid var(--line);border-radius:14px;padding:12px 8px;text-align:center}.game-stat b{display:block;font-size:17px}.game-stat span{display:block;color:var(--muted);font-size:10px;margin-top:4px}.tap-wrap{display:grid;place-items:center;padding:18px 0}.tap{width:min(72vw,270px);aspect-ratio:1;border-radius:50%;border:5px solid #b6f77d;background:radial-gradient(circle at 35% 25%,#59634e,#202a25 55%,#111713);box-shadow:0 12px 45px #a7f36b22,inset 0 0 30px #a7f36b22;color:#e5ffd1;font-size:72px;font-weight:950;touch-action:manipulation;user-select:none}.tap:active{transform:scale(.96)}.upgrade{display:flex;align-items:center;gap:10px;background:var(--panel);border:1px solid var(--line);border-radius:15px;padding:13px;margin:8px 0}.upgrade .details{flex:1}.buy{border:0;border-radius:11px;padding:10px 12px;background:var(--accent);color:#15200d;font-weight:850}.buy:disabled{opacity:.45}.shop-price{color:var(--accent);font-weight:800;font-size:12px}.notice{font-size:12px;color:var(--muted);text-align:center;margin:8px}.shop-grid{display:grid;gap:8px}</style></head>
<body><main class="wrap">
<header class="top"><div class="brand">N<span>CARD</span></div><div class="avatar" id="avatar">N</div></header>
<div class="hello" id="hello">Твоя коллекция мем-карточек</div><div class="headline">Коллекция начинается здесь.</div>
<section class="hero"><small>ТВОЙ ПРОФИЛЬ NCARD</small><strong id="balance">— AM</strong><p id="subtitle">Загружаем статистику…</p><button class="primary" id="draw">Получить карточку в боте</button></section>
<div class="stats"><div class="stat"><b id="owned">—</b><span>карточек</span></div><div class="stat"><b id="unique">—</b><span>уникальных</span></div><div class="stat"><b id="achievements">—</b><span>достижений</span></div></div>
<nav class="tabs"><button class="tab active" data-tab="collection">Моя коллекция</button><button class="tab" data-tab="catalog">Каталог</button><button class="tab" data-tab="profile">Профиль</button><button class="tab" data-tab="clicker">Кликер</button><button class="tab" data-tab="shop">Магазин</button></nav>
<section id="collection"><div class="section-title">Твои карточки</div><input class="search" id="searchCollection" placeholder="Поиск по коллекции"><div class="list" id="collectionList"><div class="loading">Загрузка…</div></div></section>
<section id="catalog" class="hidden"><div class="section-title">Каталог карточек</div><input class="search" id="searchCatalog" placeholder="Найти карточку"><div class="list" id="catalogList"></div></section>
<section id="profile" class="hidden"><div class="section-title">Профиль игрока</div><div class="list" id="profileList"></div></section><section id="clicker" class="hidden"><div class="section-title">AM-кликер</div><div class="hero"><small>ТВОЙ ДОХОД</small><strong id="gameBalance">— AM</strong><p id="passiveText">Пассивный доход начисляется, даже когда ты офлайн.</p></div><div class="tap-wrap"><button class="tap" id="tapButton">M</button></div><div class="notice" id="tapNotice">Нажимай, чтобы зарабатывать AM</div><div class="game-grid"><div class="game-stat"><b id="powerLevel">0</b><span>Сила клика</span></div><div class="game-stat"><b id="passiveLevel">0</b><span>Уровень дохода</span></div><div class="game-stat"><b id="multiLevel">0</b><span>Множитель</span></div></div><div class="section-title">Прокачка</div><div class="upgrade"><div class="details"><b>Сильнее клик</b><span>Больше AM за каждое нажатие</span></div><button class="buy" data-upgrade="power" id="upPower">Купить</button></div><div class="upgrade"><div class="details"><b>Авто-доход</b><span>AM начисляются пока ты офлайн</span></div><button class="buy" data-upgrade="passive" id="upPassive">Купить</button></div><div class="upgrade"><div class="details"><b>Множитель</b><span>Увеличивает силу каждого клика</span></div><button class="buy" data-upgrade="multiplier" id="upMultiplier">Купить</button></div></section><section id="shop" class="hidden"><div class="section-title">Магазин карточек</div><input class="search" id="searchShop" placeholder="Поиск карточки"><div class="notice">Карточки покупаются за общий баланс AM. Дубликаты разрешены.</div><div class="shop-grid" id="shopList"></div></section>
<div class="foot">NCARD · Коллекция сохраняется в базе данных бота</div>
</main>
<script>
(()=>{const tg=window.Telegram?.WebApp;if(!tg){document.body.innerHTML='<div class="empty">Открой NCARD из Telegram через меню бота.</div>';return}
tg.ready();tg.expand();try{tg.setHeaderColor("#101116");tg.setBackgroundColor("#101116")}catch(_){}
const $=id=>document.getElementById(id);let payload=null;
const money=n=>Number(n||0).toLocaleString("ru-RU")+" AM";
const rarityColor={"Обычная":"⚪","Необычная":"🟢","Редкая":"🔵","Эпическая":"🟣","Легендарная":"🟡","Мифическая":"🔴","Древняя":"🩵","Божественная":"✨","Секретная":"⚫","Эксклюзив":"💗"};
function renderList(target,items,ownedMode){if(!items.length){target.innerHTML='<div class="empty">Пока ничего нет</div>';return}target.innerHTML=items.map(c=>'<div class="item"><div class="symbol">'+(rarityColor[c.rarity]||"🎴")+'</div><div class="details"><b>'+esc(c.name)+'</b><span>'+esc(c.rarity)+' · '+money(c.value)+'</span></div><div class="count">'+(ownedMode?'×'+c.count:(c.count?'Есть':'Не получена'))+'</div></div>').join("")}
function esc(s){return String(s??"").replace(/[&<>"']/g,c=>({"&":"&amp;","<":"&lt;",">":"&gt;",'"':"&quot;","'":"&#39;"}[c]))}
function filter(input,items,target,owned){const q=input.value.trim().toLowerCase();renderList(target,items.filter(c=>(c.name+" "+c.rarity).toLowerCase().includes(q)),owned)}
function show(tab){document.querySelectorAll(".tab").forEach(b=>b.classList.toggle("active",b.dataset.tab===tab));["collection","catalog","profile","clicker","shop"].forEach(k=>$(k).classList.toggle("hidden",k!==tab))}
document.querySelectorAll(".tab").forEach(b=>b.addEventListener("click",()=>show(b.dataset.tab)));
$("draw").addEventListener("click",()=>tg.openTelegramLink("https://t.me/"+encodeURIComponent(payload.botUsername)+"?start=draw"));
const prices={"Обычная":5000,"Необычная":15000,"Редкая":50000,"Эпическая":150000,"Легендарная":500000,"Мифическая":1500000,"Древняя":5000000,"Божественная":15000000,"Секретная":50000000,"Эксклюзив":150000000};
let game=null;
function setBalance(n){$("balance").textContent=money(n);$("gameBalance").textContent=money(n);if(payload)payload.user.balance=n;}
function renderGame(g){if(!g)return;game=g;setBalance(g.balance);$("powerLevel").textContent=g.powerLevel;$("passiveLevel").textContent=g.passiveLevel;$("multiLevel").textContent=g.multiplierLevel;$("passiveText").textContent="Пассивный доход: "+money(g.passiveRate)+" в секунду · начисление до 24 часов офлайн";const costs={power:Math.floor(100*Math.pow(1.7,g.powerLevel)),passive:Math.floor(500*Math.pow(1.85,g.passiveLevel)),multiplier:Math.floor(1200*Math.pow(2,g.multiplierLevel))};for(const k of Object.keys(costs)){const el=$("up"+k[0].toUpperCase()+k.slice(1));el.textContent=money(costs[k]);el.disabled=Number(g.balance)<costs[k];}}
async function postGame(url,body={}){const r=await fetch(url,{method:"POST",headers:{"Content-Type":"application/json","X-Telegram-Init-Data":tg.initData},body:JSON.stringify(body)});const d=await r.json();if(!r.ok)throw new Error(d.error||"Ошибка");return d;}
$("tapButton").addEventListener("click",async()=>{try{const d=await postGame("/api/miniapp/click");if(d.ok){setBalance(d.balance);$("tapNotice").textContent="+"+money(d.earned)+" за клик";}else $("tapNotice").textContent="Слишком быстро — нажми ещё раз.";}catch(e){$("tapNotice").textContent=e.message;}});
document.querySelectorAll("[data-upgrade]").forEach(b=>b.addEventListener("click",async()=>{try{const d=await postGame("/api/miniapp/upgrade",{kind:b.dataset.upgrade});if(!d.ok)throw new Error("Не хватает AM.");const fresh=await(await fetch("/api/miniapp/me",{headers:{"X-Telegram-Init-Data":tg.initData}})).json();renderGame(fresh.game);$("tapNotice").textContent="Прокачка куплена. Новый уровень: "+d.level;}catch(e){$("tapNotice").textContent=e.message;}}));
function renderShop(items){const q=($("searchShop").value||"").toLowerCase();const list=(items||[]).filter(c=>(c.name+" "+c.rarity).toLowerCase().includes(q));$("shopList").innerHTML=list.map(c=>"<div class=\"item\"><div class=\"symbol\">"+(rarityColor[c.rarity]||"🎴")+"</div><div class=\"details\"><b>"+esc(c.name)+"</b><span>"+esc(c.rarity)+" · <span class=\"shop-price\">"+money(prices[c.rarity]||5000)+"</span></span></div><button class=\"buy\" data-buy=\""+esc(c.id)+"\">Купить</button></div>").join("");$("shopList").querySelectorAll("[data-buy]").forEach(b=>b.addEventListener("click",async()=>{b.disabled=true;try{const d=await postGame("/api/miniapp/shop/buy",{cardId:b.dataset.buy});setBalance(d.balance);const fresh=await(await fetch("/api/miniapp/me",{headers:{"X-Telegram-Init-Data":tg.initData}})).json();if(fresh.collection)renderList($("collectionList"),fresh.collection,true);if(fresh.catalog){payload.catalog=fresh.catalog;renderList($("catalogList"),fresh.catalog,false);}renderGame(fresh.game);$("tapNotice").textContent="Карточка добавлена: "+d.card.name;b.textContent="Куплено";}catch(e){$("tapNotice").textContent=e.message;b.disabled=false;}}));}
$("searchShop").addEventListener("input",()=>renderShop(payload?.catalog||[]));
async function load(){const controller=new AbortController();const timeout=setTimeout(()=>controller.abort(),15000);try{const r=await fetch("/api/miniapp/me",{headers:{"X-Telegram-Init-Data":tg.initData},signal:controller.signal,cache:"no-store"});const d=await r.json();if(!r.ok)throw new Error(d.error||("Ошибка загрузки профиля ("+r.status+")"));payload=d;
renderGame(d.game);
renderShop(d.catalog);
$("hello").textContent="Привет, "+(d.user.name||"коллекционер");$("avatar").textContent=(d.user.name||"N").trim().charAt(0).toUpperCase();$("balance").textContent=money(d.user.balance);$("subtitle").textContent=(d.user.title?d.user.title+" · ":"")+"Твоя коллекция и статистика";$("owned").textContent=d.stats.total;$("unique").textContent=d.stats.unique;$("achievements").textContent=d.stats.achievements;
renderList($("collectionList"),d.collection,true);renderList($("catalogList"),d.catalog,false);
$("profileList").innerHTML='<div class="item"><div class="details"><b>'+esc(d.user.name||"Игрок")+'</b><span>'+(d.user.username?"@"+esc(d.user.username):"Ник не указан")+'</span></div></div><div class="item"><div class="details"><b>'+money(d.user.balance)+'</b><span>Баланс</span></div></div><div class="item"><div class="details"><b>'+esc(d.user.title||"Не выбран")+'</b><span>Титул</span></div></div><div class="item"><div class="details"><b>'+esc(d.user.background||"Стандартный")+'</b><span>Фон профиля</span></div></div><div class="item"><div class="details"><b>'+d.stats.achievements+' / '+d.stats.achievementTotal+'</b><span>Открыто достижений</span></div></div>';
$("searchCollection").addEventListener("input",()=>filter($("searchCollection"),d.collection,$("collectionList"),true));$("searchCatalog").addEventListener("input",()=>filter($("searchCatalog"),d.catalog,$("catalogList"),false));
}catch(e){const message=e.name==="AbortError"?"Сервер не ответил за 15 секунд. Проверь соединение и открой NCARD заново.":(e.message||"Не удалось загрузить профиль.");$("collectionList").innerHTML='<div class="empty error">'+esc(message)+'</div>';$("subtitle").textContent=message;}finally{clearTimeout(timeout);}}
load();
})();
</script></body></html>`);
  });

  app.get("/api/miniapp/me", async (req, res) => {
    console.log("Mini App profile request received; initData present:", Boolean(req.get("X-Telegram-Init-Data")));
    const telegramUser = verifyInitData(req.get("X-Telegram-Init-Data"), process.env.TELEGRAM_BOT_TOKEN);
    if (!telegramUser) { console.warn("Mini App initData verification failed."); return res.status(401).json({ error: "Не удалось подтвердить Telegram-профиль. Закрой и заново открой приложение." }); }
    try {
      console.log("Mini App profile verified; loading database records.");
      if (await store.isBlocked(telegramUser.id)) return res.status(403).json({ error: "Доступ к аккаунту ограничен." });
      await store.upsertUser({
        id: telegramUser.id,
        username: telegramUser.username,
        first_name: telegramUser.first_name,
        last_name: telegramUser.last_name
      });
      const game = await store.getGameState(telegramUser.id);
      const user = await store.getUser(telegramUser.id);
      const collectionRows = await store.getCollection(telegramUser.id);
      console.log("Mini App profile data loaded; cards:", collectionRows.length);
      const counts = new Map();
      for (const card of collectionRows) counts.set(card.id, (counts.get(card.id) || 0) + 1);
      const collection = cards.filter(card => counts.has(card.id)).map(card => ({
        id: card.id, name: card.name, rarity: card.rarity, value: card.value, count: counts.get(card.id)
      }));
      const catalog = cards.map(card => ({
        id: card.id, name: card.name, rarity: card.rarity, value: card.value, count: counts.get(card.id) || 0
      }));
      const achievements = Array.isArray(user?.achievements) ? user.achievements : [];
      res.set("Cache-Control", "no-store");
      return res.json({
        botUsername: bot.botInfo?.username || "tinycammbot",
        user: {
          name: user?.name || [telegramUser.first_name, telegramUser.last_name].filter(Boolean).join(" "),
          username: user?.username || telegramUser.username || null,
          balance: user?.balance || 0,
          title: user?.title || null,
          background: user?.profileBackground || null
        },
        stats: {
          total: collectionRows.length,
          unique: counts.size,
          achievements: achievements.length,
          achievementTotal: 5
        },
        game,
        collection,
        catalog
      });
    } catch (error) {
      console.error("Mini App profile request failed:", error);
      return res.status(500).json({ error: "Не удалось загрузить данные. Попробуй позже." });
    }
  });

  function miniUser(req) { return verifyInitData(req.get("X-Telegram-Init-Data"), process.env.TELEGRAM_BOT_TOKEN); }
  app.post("/api/miniapp/click", async (req, res) => {
    const u = miniUser(req); if (!u) return res.status(401).json({ error: "Открой приложение заново через Telegram." });
    try { if (await store.isBlocked(u.id)) return res.status(403).json({ error: "Доступ ограничен." });
      await store.upsertUser({ id:u.id, username:u.username, first_name:u.first_name, last_name:u.last_name });
      return res.json(await store.clickGame(u.id));
    } catch (e) { console.error("Clicker tap failed:",e); return res.status(500).json({error:"Не удалось сохранить нажатие."}); }
  });
  app.post("/api/miniapp/upgrade", async (req, res) => {
    const u = miniUser(req); if (!u) return res.status(401).json({error:"Открой приложение заново через Telegram."});
    try { if (await store.isBlocked(u.id)) return res.status(403).json({error:"Доступ ограничен."});
      await store.upsertUser({id:u.id,username:u.username,first_name:u.first_name,last_name:u.last_name});
      return res.json(await store.upgradeGame(u.id,String(req.body?.kind||"")));
    } catch(e) { console.error("Clicker upgrade failed:",e); return res.status(400).json({error:"Не удалось купить улучшение."}); }
  });
  app.post("/api/miniapp/shop/buy", async (req, res) => {
    const u = miniUser(req); if (!u) return res.status(401).json({error:"Открой приложение заново через Telegram."});
    try { if (await store.isBlocked(u.id)) return res.status(403).json({error:"Доступ ограничен."});
      await store.upsertUser({id:u.id,username:u.username,first_name:u.first_name,last_name:u.last_name});
      const card = cards.find(c => c.id === String(req.body?.cardId||"")); if (!card) return res.status(404).json({error:"Карточка не найдена."});
      const prices = {"Обычная":5000,"Необычная":15000,"Редкая":50000,"Эпическая":150000,"Легендарная":500000,"Мифическая":1500000,"Древняя":5000000,"Божественная":15000000,"Секретная":50000000,"Эксклюзив":150000000};
      const result = await store.buyShopCard(u.id,card,prices[card.rarity]||5000);
      if (!result.ok) return res.status(409).json({...result,error:"Недостаточно AM."});
      return res.json({...result,card:{id:card.id,name:card.name,rarity:card.rarity}});
    } catch(e) { console.error("Shop purchase failed:",e); return res.status(500).json({error:"Покупка не прошла."}); }
  });
  bot.command("app", async ctx => {
    if (ctx.chat?.type !== "private") return ctx.reply("Открой приложение в личном чате с ботом.");
    return ctx.reply("NCARD · Твоя коллекция, каталог и профиль", {
      reply_markup: new InlineKeyboard().webApp("Открыть NCARD", appUrl)
    });
  });

  bot.api.setChatMenuButton({
    menu_button: { type: "web_app", text: "NCARD", web_app: { url: appUrl } }
  }).then(() => console.log("Telegram Mini App menu button configured."))
    .catch(error => console.warn("Could not configure Mini App menu button:", error.message));
};
