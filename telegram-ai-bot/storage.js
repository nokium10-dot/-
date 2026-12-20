const { Pool } = require("pg");

const pool = process.env.DATABASE_URL
  ? new Pool({
      connectionString: process.env.DATABASE_URL,
      ssl: process.env.PGSSLMODE === "disable" ? false : { rejectUnauthorized: false },
      max: 5,
      idleTimeoutMillis: 30000,
      connectionTimeoutMillis: 10000
    })
  : null;

const memory = {
  users: new Map(),
  cooldowns: new Map(),
  cards: [],
  groupMembers: new Map(),
  nextCopyId: 1,
  blockedUsers: new Set()
};

function memoryUser(id) {
  const key = Number(id);
  if (!memory.users.has(key)) {
    memory.users.set(key, {
      id: key, username: null, name: "", balance: 0,
      achievements: [], views: 0, title: null, profileBackground: null
    });
  }
  return memory.users.get(key);
}

async function init() {
  if (!pool) {
    console.warn("DATABASE_URL is not configured. NCARD is using temporary in-memory storage.");
    return;
  }
  await pool.query(`
    CREATE TABLE IF NOT EXISTS ncard_users (
      telegram_id BIGINT PRIMARY KEY,
      username TEXT,
      display_name TEXT NOT NULL DEFAULT '',
      balance BIGINT NOT NULL DEFAULT 0,
      title TEXT,
      profile_background TEXT,
      achievements JSONB NOT NULL DEFAULT '[]'::jsonb,
      profile_views BIGINT NOT NULL DEFAULT 0,
      created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
      updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
    );
    ALTER TABLE ncard_users ADD COLUMN IF NOT EXISTS title TEXT;
    ALTER TABLE ncard_users ADD COLUMN IF NOT EXISTS profile_background TEXT;
    ALTER TABLE ncard_users ADD COLUMN IF NOT EXISTS achievements JSONB NOT NULL DEFAULT '[]'::jsonb;
    ALTER TABLE ncard_users ADD COLUMN IF NOT EXISTS balance BIGINT NOT NULL DEFAULT 0;

    CREATE TABLE IF NOT EXISTS ncard_cards (
      id BIGSERIAL PRIMARY KEY,
      telegram_id BIGINT NOT NULL REFERENCES ncard_users(telegram_id) ON DELETE CASCADE,
      card_key TEXT NOT NULL,
      model TEXT NOT NULL,
      brand TEXT NOT NULL,
      rarity TEXT NOT NULL,
      value BIGINT NOT NULL,
      obtained_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
    );
    CREATE INDEX IF NOT EXISTS ncard_cards_user_idx ON ncard_cards(telegram_id);
    CREATE INDEX IF NOT EXISTS ncard_cards_rarity_idx ON ncard_cards(telegram_id, rarity);

    CREATE TABLE IF NOT EXISTS ncard_cooldowns (
      telegram_id BIGINT PRIMARY KEY REFERENCES ncard_users(telegram_id) ON DELETE CASCADE,
      until_ms BIGINT NOT NULL
    );
    CREATE TABLE IF NOT EXISTS ncard_group_members (
      chat_id BIGINT NOT NULL,
      telegram_id BIGINT NOT NULL REFERENCES ncard_users(telegram_id) ON DELETE CASCADE,
      last_seen TIMESTAMPTZ NOT NULL DEFAULT NOW(),
      PRIMARY KEY(chat_id, telegram_id)
    );
    CREATE INDEX IF NOT EXISTS ncard_group_rank_idx ON ncard_group_members(chat_id, telegram_id);
    CREATE TABLE IF NOT EXISTS ncard_card_assets (
      card_key TEXT PRIMARY KEY,
      telegram_file_id TEXT NOT NULL,
      updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
    );
    CREATE TABLE IF NOT EXISTS ncard_user_blocks (
      telegram_id BIGINT PRIMARY KEY REFERENCES ncard_users(telegram_id) ON DELETE CASCADE,
      reason TEXT NOT NULL DEFAULT '',
      blocked_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
    );
    CREATE TABLE IF NOT EXISTS ncard_clicker (telegram_id BIGINT PRIMARY KEY REFERENCES ncard_users(telegram_id) ON DELETE CASCADE,power_level INTEGER NOT NULL DEFAULT 0,passive_level INTEGER NOT NULL DEFAULT 0,multiplier_level INTEGER NOT NULL DEFAULT 0,last_click_at BIGINT NOT NULL DEFAULT 0,last_claim_at BIGINT NOT NULL DEFAULT 0);
    CREATE TABLE IF NOT EXISTS ncard_system_flags (flag TEXT PRIMARY KEY,value TEXT NOT NULL,created_at TIMESTAMPTZ NOT NULL DEFAULT NOW());
    CREATE TABLE IF NOT EXISTS ncard_wipe_notices (telegram_id BIGINT PRIMARY KEY,sent_at TIMESTAMPTZ);
    CREATE TABLE IF NOT EXISTS ncard_admin_log (
      id BIGSERIAL PRIMARY KEY,
      owner_id BIGINT NOT NULL,
      target_id BIGINT NOT NULL,
      card_key TEXT NOT NULL,
      rarity TEXT NOT NULL,
      created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
    );
  `);
  console.log("NCARD PostgreSQL storage initialized.");
}

async function upsertUser(from) {
  const name = [from.first_name, from.last_name].filter(Boolean).join(" ");
  if (!pool) {
    const u = memoryUser(from.id);
    u.username = from.username || u.username;
    u.name = name || u.name;
    return { ...u };
  }
  const r = await pool.query(
    `INSERT INTO ncard_users(telegram_id, username, display_name)
     VALUES($1,$2,$3)
     ON CONFLICT(telegram_id) DO UPDATE SET
       username=COALESCE(EXCLUDED.username,ncard_users.username),
       display_name=CASE WHEN EXCLUDED.display_name='' THEN ncard_users.display_name ELSE EXCLUDED.display_name END,
       updated_at=NOW()
     RETURNING telegram_id,username,display_name,balance,achievements,profile_views,title,profile_background`,
    [String(from.id), from.username || null, name]
  );
  return mapUser(r.rows[0]);
}

function mapUser(u) {
  if (!u) return null;
  return {
    id: Number(u.telegram_id), username: u.username, name: u.display_name,
    balance: Number(u.balance || 0), achievements: u.achievements || [],
    views: Number(u.profile_views || 0), title: u.title,
    profileBackground: u.profile_background
  };
}

async function getUserByUsername(username) {
  const clean = String(username || "").trim().replace(/^@/, "").toLowerCase();
  if (!clean) return null;
  if (!pool) {
    for (const user of memory.users.values()) {
      if (String(user.username || "").toLowerCase() === clean) return { ...user };
    }
    return null;
  }
  const r = await pool.query(
    "SELECT telegram_id,username,display_name,balance,achievements,profile_views,title,profile_background FROM ncard_users WHERE LOWER(username)=LOWER($1) LIMIT 1",
    [clean]
  );
  return mapUser(r.rows[0]);
}

async function getUser(userId) {
  if (!pool) return { ...memoryUser(userId) };
  const r = await pool.query(
    "SELECT telegram_id,username,display_name,balance,achievements,profile_views,title,profile_background FROM ncard_users WHERE telegram_id=$1",
    [String(userId)]
  );
  return mapUser(r.rows[0]);
}

async function recordGroupMember(chatId, userId) {
  if (!chatId || !userId) return;
  if (!pool) {
    const key = String(chatId);
    if (!memory.groupMembers.has(key)) memory.groupMembers.set(key, new Set());
    memory.groupMembers.get(key).add(Number(userId));
    return;
  }
  await pool.query(
    `INSERT INTO ncard_group_members(chat_id,telegram_id)
     VALUES($1,$2) ON CONFLICT(chat_id,telegram_id)
     DO UPDATE SET last_seen=NOW()`,
    [String(chatId), String(userId)]
  );
}

async function getCooldown(userId) {
  if (!pool) return memory.cooldowns.get(Number(userId)) || 0;
  const r = await pool.query("SELECT until_ms FROM ncard_cooldowns WHERE telegram_id=$1", [String(userId)]);
  return r.rowCount ? Number(r.rows[0].until_ms) : 0;
}

async function claimCooldown(userId, now, duration) {
  const until = now + duration;
  if (!pool) {
    const current = memory.cooldowns.get(Number(userId)) || 0;
    if (current > now) return { ok: false, until: current };
    memory.cooldowns.set(Number(userId), until);
    return { ok: true, until };
  }
  const r = await pool.query(
    `INSERT INTO ncard_cooldowns(telegram_id,until_ms)
     VALUES($1,$2)
     ON CONFLICT(telegram_id) DO UPDATE SET until_ms=EXCLUDED.until_ms
     WHERE ncard_cooldowns.until_ms <= $3
     RETURNING until_ms`,
    [String(userId), String(until), String(now)]
  );
  if (r.rowCount) return { ok: true, until: Number(r.rows[0].until_ms) };
  return { ok: false, until: await getCooldown(userId) };
}

async function setCooldown(userId, untilMs) {
  if (!pool) {
    memory.cooldowns.set(Number(userId), untilMs);
    return;
  }
  await pool.query(
    `INSERT INTO ncard_cooldowns(telegram_id,until_ms) VALUES($1,$2)
     ON CONFLICT(telegram_id) DO UPDATE SET until_ms=EXCLUDED.until_ms`,
    [String(userId), String(untilMs)]
  );
}

async function addCard(userId, card) {
  if (!pool) {
    const u = memoryUser(userId);
    const entry = { ...card, copyId: memory.nextCopyId++, obtainedAt: Date.now() };
    memory.cards.push({ userId: Number(userId), ...entry });
    return entry;
  }
  const r = await pool.query(
    `INSERT INTO ncard_cards(telegram_id,card_key,model,brand,rarity,value)
     VALUES($1,$2,$3,$4,$5,$6)
     RETURNING id,obtained_at`,
    [String(userId), card.id, card.name, card.brand, card.rarity, card.value]
  );
  return { ...card, copyId: Number(r.rows[0].id), obtainedAt: new Date(r.rows[0].obtained_at).getTime() };
}


async function removeCards(userId, cardKey, quantity = 1) {
  const count = Math.max(1, Math.floor(Number(quantity) || 1));
  if (!pool) {
    let removed = 0;
    for (let i = memory.cards.length - 1; i >= 0 && removed < count; i--) {
      if (memory.cards[i].userId === Number(userId) && memory.cards[i].id === cardKey) {
        memory.cards.splice(i, 1);
        removed++;
      }
    }
    return removed;
  }
  const result = await pool.query(
    `DELETE FROM ncard_cards
     WHERE id IN (
       SELECT id FROM ncard_cards
       WHERE telegram_id=$1 AND card_key=$2
       ORDER BY obtained_at ASC, id ASC
       LIMIT $3
     )`,
    [String(userId), cardKey, count]
  );
  return result.rowCount;
}

async function getCollection(userId) {
  if (!pool) return memory.cards.filter(c => c.userId === Number(userId)).map(({ userId: _id, ...c }) => c);
  const r = await pool.query(
    "SELECT id AS copy_id,card_key AS id,model AS name,brand,rarity,value,obtained_at FROM ncard_cards WHERE telegram_id=$1 ORDER BY obtained_at DESC",
    [String(userId)]
  );
  return r.rows.map(c => ({
    ...c, copyId: Number(c.copy_id), value: Number(c.value),
    obtainedAt: new Date(c.obtained_at).getTime()
  }));
}

async function getGroupRanking(chatId, limit = 10) {
  if (!pool) {
    const ids = memory.groupMembers.get(String(chatId)) || new Set();
    return [...ids].map(id => {
      const u = memory.users.get(id);
      return u ? { id, name: u.name, username: u.username, count: memory.cards.filter(c => c.userId === id).length } : null;
    }).filter(Boolean).sort((a,b) => b.count-a.count).slice(0, limit);
  }
  const r = await pool.query(
    `SELECT u.telegram_id,u.display_name,u.username,COUNT(c.id)::int AS card_count
     FROM ncard_group_members gm
     JOIN ncard_users u ON u.telegram_id=gm.telegram_id
     LEFT JOIN ncard_cards c ON c.telegram_id=u.telegram_id
     WHERE gm.chat_id=$1
     GROUP BY u.telegram_id,u.display_name,u.username
     ORDER BY card_count DESC,u.display_name ASC LIMIT $2`,
    [String(chatId), limit]
  );
  return r.rows.map(u => ({
    id: Number(u.telegram_id), name: u.display_name,
    username: u.username, count: u.card_count
  }));
}

async function massUpgrade(userId, rarity, nextRarity, nextValue, chancePercent) {
  const chance = Math.max(0, Math.min(100, Number(chancePercent) || 0));
  if (!pool) {
    const owned = memory.cards.filter(c => c.userId === Number(userId) && c.rarity === rarity);
    const results = [];
    for (const card of owned) {
      if (Math.random() * 100 < chance) {
        card.rarity = nextRarity;
        card.value = nextValue;
        results.push({ name: card.name, rarity: nextRarity });
      }
    }
    return {
      attempted: owned.length,
      upgraded: results.length,
      failed: owned.length - results.length,
      chance,
      results
    };
  }

  const client = await pool.connect();
  try {
    await client.query("BEGIN");
    const selected = await client.query(
      "SELECT id,model FROM ncard_cards WHERE telegram_id=$1 AND rarity=$2 ORDER BY id FOR UPDATE",
      [String(userId), rarity]
    );
    const results = [];
    for (const card of selected.rows) {
      if (Math.random() * 100 < chance) {
        await client.query(
          "UPDATE ncard_cards SET rarity=$2,value=$3 WHERE id=$1",
          [card.id, nextRarity, nextValue]
        );
        results.push({ name: card.model, rarity: nextRarity });
      }
    }
    await client.query("COMMIT");
    return {
      attempted: selected.rows.length,
      upgraded: results.length,
      failed: selected.rows.length - results.length,
      chance,
      results
    };
  } catch (error) {
    await client.query("ROLLBACK");
    throw error;
  } finally {
    client.release();
  }
}

async function addBalance(userId, amount) {
  if (!Number.isSafeInteger(amount)) throw new Error("Balance amount must be a safe integer.");
  if (!pool) {
    const u = memoryUser(userId);
    u.balance += amount;
    return u.balance;
  }
  const r = await pool.query(
    "UPDATE ncard_users SET balance=balance+$2,updated_at=NOW() WHERE telegram_id=$1 RETURNING balance",
    [String(userId), amount]
  );
  if (!r.rowCount) throw new Error("User not found.");
  return Number(r.rows[0].balance);
}

async function awardAchievement(userId, achievementId, rewardRubles = 0) {
  if (!pool) {
    const u = memoryUser(userId);
    if (u.achievements.includes(achievementId)) return false;
    u.achievements.push(achievementId);
    u.balance += rewardRubles;
    return true;
  }
  const r = await pool.query(
    `UPDATE ncard_users
     SET achievements=achievements || to_jsonb($2::text),
         balance=balance+$3,updated_at=NOW()
     WHERE telegram_id=$1 AND NOT (achievements ? $2)
     RETURNING telegram_id`,
    [String(userId), achievementId, rewardRubles]
  );
  return r.rowCount > 0;
}

async function setProfileField(userId, field, value) {
  const columns = { title: "title", profileBackground: "profile_background" };
  const column = columns[field];
  if (!column) throw new Error("Unsupported profile field.");
  if (!pool) {
    memoryUser(userId)[field] = value;
    return;
  }
  await pool.query(`UPDATE ncard_users SET ${column}=$2,updated_at=NOW() WHERE telegram_id=$1`, [String(userId), value]);
}

async function setCardPhoto(cardKey, fileId) {
  if (!pool) {
    memory.cardAssets ||= new Map();
    memory.cardAssets.set(cardKey, fileId);
    return;
  }
  await pool.query(
    "INSERT INTO ncard_card_assets(card_key,telegram_file_id) VALUES($1,$2) ON CONFLICT(card_key) DO UPDATE SET telegram_file_id=EXCLUDED.telegram_file_id,updated_at=NOW()",
    [cardKey, fileId]
  );
}

async function getCardPhoto(cardKey) {
  if (!pool) return memory.cardAssets?.get(cardKey) || null;
  const r = await pool.query("SELECT telegram_file_id FROM ncard_card_assets WHERE card_key=$1", [cardKey]);
  return r.rowCount ? r.rows[0].telegram_file_id : null;
}

async function setCardVideo(cardKey, fileId) {
  if (!pool) {
    memory.cardVideos ||= new Map();
    memory.cardVideos.set(cardKey, fileId);
    return;
  }
  await pool.query(
    "INSERT INTO ncard_card_assets(card_key,telegram_file_id) VALUES($1,$2) ON CONFLICT(card_key) DO UPDATE SET telegram_file_id=EXCLUDED.telegram_file_id,updated_at=NOW()",
    [`video:${cardKey}`, fileId]
  );
}

async function getCardVideo(cardKey) {
  if (!pool) return memory.cardVideos?.get(cardKey) || null;
  const r = await pool.query("SELECT telegram_file_id FROM ncard_card_assets WHERE card_key=$1", [`video:${cardKey}`]);
  return r.rowCount ? r.rows[0].telegram_file_id : null;
}

async function setBalance(userId, amount) {
  if (!Number.isSafeInteger(amount) || amount < 0) throw new Error("Balance must be a non-negative safe integer.");
  if (!pool) {
    const u = memoryUser(userId);
    u.balance = amount;
    return u.balance;
  }
  const r = await pool.query(
    "UPDATE ncard_users SET balance=$2,updated_at=NOW() WHERE telegram_id=$1 RETURNING balance",
    [String(userId), amount]
  );
  if (!r.rowCount) throw new Error("User not found.");
  return Number(r.rows[0].balance);
}

async function clearCardPhoto(cardKey) {
  if (!pool) {
    memory.cardAssets?.delete(cardKey);
    return;
  }
  await pool.query("DELETE FROM ncard_card_assets WHERE card_key=$1", [cardKey]);
}

async function isBlocked(userId) {
  if (!pool) return memory.blockedUsers.has(Number(userId));
  const r = await pool.query("SELECT 1 FROM ncard_user_blocks WHERE telegram_id=$1", [String(userId)]);
  return r.rowCount > 0;
}

async function setBlocked(userId, blocked, reason = "") {
  if (!pool) {
    if (blocked) memory.blockedUsers.add(Number(userId));
    else memory.blockedUsers.delete(Number(userId));
    return;
  }
  if (blocked) {
    await pool.query("INSERT INTO ncard_users(telegram_id) VALUES($1) ON CONFLICT(telegram_id) DO NOTHING", [String(userId)]);
    await pool.query(
      "INSERT INTO ncard_user_blocks(telegram_id,reason) VALUES($1,$2) ON CONFLICT(telegram_id) DO UPDATE SET reason=EXCLUDED.reason,blocked_at=NOW()",
      [String(userId), reason]
    );
  } else {
    await pool.query("DELETE FROM ncard_user_blocks WHERE telegram_id=$1", [String(userId)]);
  }
}

async function getRecentUsers(limit = 10, offset = 0) {
  const safeLimit = Math.max(1, Math.min(20, Math.floor(Number(limit) || 10)));
  const safeOffset = Math.max(0, Math.floor(Number(offset) || 0));
  if (!pool) {
    return [...memory.users.values()]
      .sort((a, b) => b.id - a.id)
      .slice(safeOffset, safeOffset + safeLimit)
      .map(u => ({
        id: u.id, username: u.username, name: u.name,
        balance: Number(u.balance || 0),
        cardCount: memory.cards.filter(c => c.userId === u.id).length
      }));
  }
  const r = await pool.query(
    `SELECT u.telegram_id,u.username,u.display_name,u.balance,
       (SELECT COUNT(*) FROM ncard_cards c WHERE c.telegram_id=u.telegram_id)::int AS card_count
     FROM ncard_users u
     ORDER BY u.updated_at DESC,u.created_at DESC
     LIMIT $1 OFFSET $2`,
    [safeLimit, safeOffset]
  );
  return r.rows.map(u => ({
    id: Number(u.telegram_id), username: u.username, name: u.display_name,
    balance: Number(u.balance || 0), cardCount: Number(u.card_count || 0)
  }));
}

async function getBlockedUsers(limit = 10, offset = 0) {
  const safeLimit = Math.max(1, Math.min(20, Math.floor(Number(limit) || 10)));
  const safeOffset = Math.max(0, Math.floor(Number(offset) || 0));
  if (!pool) {
    return [...memory.blockedUsers]
      .slice(safeOffset, safeOffset + safeLimit)
      .map(id => {
        const u = memory.users.get(Number(id)) || {};
        return { id: Number(id), username: u.username || null, name: u.name || "", reason: "Заблокирован владельцем" };
      });
  }
  const r = await pool.query(
    `SELECT b.telegram_id,u.username,u.display_name,b.reason
     FROM ncard_user_blocks b
     LEFT JOIN ncard_users u ON u.telegram_id=b.telegram_id
     ORDER BY b.blocked_at DESC
     LIMIT $1 OFFSET $2`,
    [safeLimit, safeOffset]
  );
  return r.rows.map(u => ({
    id: Number(u.telegram_id), username: u.username, name: u.display_name,
    reason: u.reason || ""
  }));
}

async function getStats() {
  if (!pool) {
    return {
      users: memory.users.size,
      cards: memory.cards.length,
      balance: [...memory.users.values()].reduce((n,u) => n + u.balance, 0)
    };
  }
  const r = await pool.query(
    "SELECT (SELECT COUNT(*) FROM ncard_users)::int AS users,(SELECT COUNT(*) FROM ncard_cards)::int AS cards,(SELECT COALESCE(SUM(balance),0) FROM ncard_users)::bigint AS balance"
  );
  return { ...r.rows[0], balance: Number(r.rows[0].balance) };
}

async function logAdminGrant(ownerId, targetId, card) {
  if (!pool) return;
  await pool.query(
    "INSERT INTO ncard_admin_log(owner_id,target_id,card_key,rarity) VALUES($1,$2,$3,$4)",
    [String(ownerId), String(targetId), card.id, card.rarity]
  );
}


async function getGameState(userId, now = Date.now()) {
  if (!pool) {
    memory.clicker ||= new Map();
    const u = memoryUser(userId);
    const g = memory.clicker.get(Number(userId)) || { powerLevel: 0, passiveLevel: 0, multiplierLevel: 0, lastClaimAt: now, lastClickAt: 0 };
    const rate = g.passiveLevel * 2;
    const earned = Math.min(86400, Math.max(0, Math.floor((now - g.lastClaimAt) / 1000))) * rate;
    u.balance += earned; g.lastClaimAt = now; memory.clicker.set(Number(userId), g);
    return { ...g, balance: u.balance, passiveRate: rate, clickPower: (1 + g.powerLevel) * (1 + g.multiplierLevel), earned };
  }
  const client = await pool.connect();
  try {
    await client.query("BEGIN");
    await client.query("INSERT INTO ncard_clicker(telegram_id,last_claim_at) VALUES($1,$2) ON CONFLICT(telegram_id) DO NOTHING", [String(userId), now]);
    const q = await client.query("SELECT * FROM ncard_clicker WHERE telegram_id=$1 FOR UPDATE", [String(userId)]);
    const g = q.rows[0], rate = Number(g.passive_level) * 2;
    const seconds = Math.min(86400, Math.max(0, Math.floor((now - Number(g.last_claim_at)) / 1000)));
    const earned = seconds * rate;
    if (earned > 0) await client.query("UPDATE ncard_users SET balance=balance+$2,updated_at=NOW() WHERE telegram_id=$1", [String(userId), earned]);
    await client.query("UPDATE ncard_clicker SET last_claim_at=$2 WHERE telegram_id=$1", [String(userId), now]);
    const u = await client.query("SELECT balance FROM ncard_users WHERE telegram_id=$1", [String(userId)]);
    await client.query("COMMIT");
    return { powerLevel: Number(g.power_level), passiveLevel: Number(g.passive_level), multiplierLevel: Number(g.multiplier_level), balance: Number(u.rows[0]?.balance || 0), passiveRate: rate, clickPower: (1 + Number(g.power_level)) * (1 + Number(g.multiplier_level)), earned };
  } catch (error) { await client.query("ROLLBACK"); throw error; }
  finally { client.release(); }
}

async function clickGame(userId, now = Date.now()) {
  if (!pool) {
    memory.clicker ||= new Map();
    const u = memoryUser(userId);
    const g = memory.clicker.get(Number(userId)) || { powerLevel: 0, passiveLevel: 0, multiplierLevel: 0, lastClaimAt: now, lastClickAt: 0 };
    if (now - g.lastClickAt < 120) return { ok: false, balance: u.balance, waitMs: 120 - (now - g.lastClickAt) };
    const earned = (1 + g.powerLevel) * (1 + g.multiplierLevel);
    u.balance += earned; g.lastClickAt = now; memory.clicker.set(Number(userId), g);
    return { ok: true, earned, balance: u.balance };
  }
  const r = await pool.query(
    "WITH gate AS (UPDATE ncard_clicker SET last_click_at=$2 WHERE telegram_id=$1 AND last_click_at <= $2-120 RETURNING power_level,multiplier_level), payout AS (UPDATE ncard_users SET balance=balance+(SELECT (1+power_level)*(1+multiplier_level) FROM gate),updated_at=NOW() WHERE telegram_id=$1 AND EXISTS(SELECT 1 FROM gate) RETURNING balance) SELECT payout.balance,(1+gate.power_level)*(1+gate.multiplier_level) AS earned FROM payout CROSS JOIN gate",
    [String(userId), now]
  );
  if (r.rowCount) return { ok: true, earned: Number(r.rows[0].earned), balance: Number(r.rows[0].balance) };
  const u = await getUser(userId);
  return { ok: false, balance: u?.balance || 0, waitMs: 120 };
}

async function upgradeGame(userId, kind) {
  const configs = { power: { column: "power_level", base: 100, factor: 1.7 }, passive: { column: "passive_level", base: 500, factor: 1.85 }, multiplier: { column: "multiplier_level", base: 1200, factor: 2 } };
  const cfg = configs[kind]; if (!cfg) throw new Error("Unknown upgrade.");
  if (!pool) {
    memory.clicker ||= new Map();
    const u = memoryUser(userId), g = memory.clicker.get(Number(userId)) || { powerLevel: 0, passiveLevel: 0, multiplierLevel: 0, lastClaimAt: Date.now(), lastClickAt: 0 };
    const key = kind === "power" ? "powerLevel" : kind === "passive" ? "passiveLevel" : "multiplierLevel";
    const cost = Math.floor(cfg.base * Math.pow(cfg.factor, g[key]));
    if (u.balance < cost) return { ok: false, balance: u.balance, cost };
    u.balance -= cost; g[key]++; memory.clicker.set(Number(userId), g);
    return { ok: true, balance: u.balance, level: g[key], cost };
  }
  const client = await pool.connect();
  try {
    await client.query("BEGIN");
    await client.query("INSERT INTO ncard_clicker(telegram_id,last_claim_at) VALUES($1,$2) ON CONFLICT(telegram_id) DO NOTHING", [String(userId), Date.now()]);
    const q = await client.query("SELECT u.balance,g.power_level,g.passive_level,g.multiplier_level FROM ncard_users u JOIN ncard_clicker g USING(telegram_id) WHERE u.telegram_id=$1 FOR UPDATE OF u,g", [String(userId)]);
    if (!q.rowCount) throw new Error("User not found.");
    const row = q.rows[0], level = Number(row[cfg.column]), cost = Math.floor(cfg.base * Math.pow(cfg.factor, level));
    if (Number(row.balance) < cost) { await client.query("ROLLBACK"); return { ok: false, balance: Number(row.balance), cost }; }
    await client.query("UPDATE ncard_users SET balance=balance-$2,updated_at=NOW() WHERE telegram_id=$1", [String(userId), cost]);
    await client.query("UPDATE ncard_clicker SET " + cfg.column + "=" + cfg.column + "+1 WHERE telegram_id=$1", [String(userId)]);
    const updated = await client.query("SELECT balance FROM ncard_users WHERE telegram_id=$1", [String(userId)]);
    await client.query("COMMIT");
    return { ok: true, balance: Number(updated.rows[0].balance), level: level + 1, cost };
  } catch (error) { await client.query("ROLLBACK"); throw error; }
  finally { client.release(); }
}

async function buyShopCard(userId, card, price) {
  if (!Number.isSafeInteger(price) || price < 1) throw new Error("Invalid card price.");
  if (!pool) {
    const u = memoryUser(userId);
    if (u.balance < price) return { ok: false, balance: u.balance };
    u.balance -= price; await addCard(userId, card);
    return { ok: true, balance: u.balance };
  }
  const client = await pool.connect();
  try {
    await client.query("BEGIN");
    const debit = await client.query("UPDATE ncard_users SET balance=balance-$2,updated_at=NOW() WHERE telegram_id=$1 AND balance >= $2 RETURNING balance", [String(userId), price]);
    if (!debit.rowCount) {
      const current = await client.query("SELECT balance FROM ncard_users WHERE telegram_id=$1", [String(userId)]);
      await client.query("ROLLBACK");
      return { ok: false, balance: Number(current.rows[0]?.balance || 0) };
    }
    await client.query("INSERT INTO ncard_cards(telegram_id,card_key,model,brand,rarity,value) VALUES($1,$2,$3,$4,$5,$6)", [String(userId), card.id, card.name, card.brand || "Mellstroy", card.rarity, card.value]);
    await client.query("COMMIT");
    return { ok: true, balance: Number(debit.rows[0].balance) };
  } catch (error) { await client.query("ROLLBACK"); throw error; }
  finally { client.release(); }
}

async function runCardWipeOnce() {
  if (!pool) throw new Error("Card wipe requires persistent PostgreSQL storage.");
  const client = await pool.connect();
  try {
    await client.query("BEGIN");
    await client.query("CREATE TABLE IF NOT EXISTS ncard_system_flags(flag TEXT PRIMARY KEY,value TEXT NOT NULL,created_at TIMESTAMPTZ NOT NULL DEFAULT NOW())");
    await client.query("CREATE TABLE IF NOT EXISTS ncard_wipe_notices(telegram_id BIGINT PRIMARY KEY,sent_at TIMESTAMPTZ)");
    const exists = await client.query("SELECT 1 FROM ncard_system_flags WHERE flag='full_card_wipe_2026_12'");
    if (exists.rowCount) { await client.query("COMMIT"); return { performed: false, recipients: 0, deleted: 0 }; }
    await client.query("INSERT INTO ncard_wipe_notices(telegram_id) SELECT telegram_id FROM ncard_users ON CONFLICT DO NOTHING");
    const deleted = await client.query("DELETE FROM ncard_cards");
    await client.query("INSERT INTO ncard_system_flags(flag,value) VALUES('full_card_wipe_2026_12','completed')");
    await client.query("COMMIT");
    const count = await pool.query("SELECT COUNT(*)::int AS n FROM ncard_wipe_notices WHERE sent_at IS NULL");
    return { performed: true, recipients: Number(count.rows[0].n), deleted: deleted.rowCount };
  } catch (error) { await client.query("ROLLBACK"); throw error; }
  finally { client.release(); }
}
async function getPendingWipeNotices(limit = 100) {
  if (!pool) return [];
  const r = await pool.query("SELECT telegram_id FROM ncard_wipe_notices WHERE sent_at IS NULL ORDER BY telegram_id LIMIT $1", [limit]);
  return r.rows.map(row => Number(row.telegram_id));
}
async function markWipeNoticeSent(userId) {
  if (pool) await pool.query("UPDATE ncard_wipe_notices SET sent_at=NOW() WHERE telegram_id=$1", [String(userId)]);
}

async function close() {
  if (pool) await pool.end();
}

module.exports = {
  init, upsertUser, getUser, getUserByUsername, recordGroupMember, getCooldown, claimCooldown,
  setCooldown, addCard, removeCards, getCollection, getGroupRanking, addBalance,
  awardAchievement, setProfileField, massUpgrade, isBlocked, setBlocked, setCardPhoto, getCardPhoto, setCardVideo, getCardVideo, setBalance, clearCardPhoto, getStats, logAdminGrant, close,
  getRecentUsers, getBlockedUsers, getGameState, clickGame, upgradeGame, buyShopCard,
  runCardWipeOnce, getPendingWipeNotices, markWipeNoticeSent,
  persistent: Boolean(pool)
};
