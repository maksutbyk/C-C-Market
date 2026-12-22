'use strict';
/* ============================================================
   C-C-Market — mobil arayüz
   Özellikler: barkod okutma, marketler arası fiyat karşılaştırma,
   son alınan fiyat, zam/indirim bildirimleri, topluluk fiyatları,
   fiş okutma + puan, market sadakati (hediye çeki), SKT takibi.
   ============================================================ */

const state = {
  user: null, stores: [], products: [], notifications: [],
  pantry: [], coupons: [], community: [], drops: [], detail: null,
};
const uid = 'u0';

// Kendi yayın siteni buraya yazarsan paylaşım o adrese gider.
// Boş bırakırsan çalıştığın adres paylaşılır (ör. http://localhost:3000).
const SITE_URL = '';

// ---------- yardımcılar ----------
const esc = s => String(s).replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
const TL = n => Number(n).toLocaleString('tr-TR', { minimumFractionDigits: 2, maximumFractionDigits: 2 }) + ' ₺';
const fmtDate = iso => {
  const A = ['Oca', 'Şub', 'Mar', 'Nis', 'May', 'Haz', 'Tem', 'Ağu', 'Eyl', 'Eki', 'Kas', 'Ara'];
  const d = new Date(iso + 'T12:00:00Z');
  return d.getUTCDate() + ' ' + A[d.getUTCMonth()] + ' ' + d.getUTCFullYear();
};
const agoTR = iso => {
  const g = Math.round((Date.now() - new Date(iso + 'T12:00:00Z').getTime()) / 86400000);
  if (g <= 0) return 'bugün';
  if (g === 1) return 'dün';
  if (g < 30) return g + ' gün önce';
  return Math.floor(g / 30) + ' ay önce';
};

const ICON = {
  home: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M3 10.5 12 3l9 7.5V21a1 1 0 0 1-1 1h-5v-7h-6v7H4a1 1 0 0 1-1-1z"/></svg>',
  scan: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round"><path d="M4 8V6a2 2 0 0 1 2-2h2M16 4h2a2 2 0 0 1 2 2v2M20 16v2a2 2 0 0 1-2 2h-2M8 20H6a2 2 0 0 1-2-2v-2M4 12h16"/></svg>',
  tag: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M20.6 13.4 13.4 20.6a2 2 0 0 1-2.8 0L3 13V3h10l7.6 7.6a2 2 0 0 1 0 2.8z"/><circle cx="7.5" cy="7.5" r="1.5"/></svg>',
  star: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M8 21h8M12 17v4M17 4H7v5a5 5 0 0 0 10 0V4zM7 6H4a1 1 0 0 0-1 1c0 2 1.5 3.5 4 3.5M17 6h3a1 1 0 0 1 1 1c0 2-1.5 3.5-4 3.5"/></svg>',
  bell: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M18 8a6 6 0 1 0-12 0c0 7-3 9-3 9h18s-3-2-3-9M10.3 21a2 2 0 0 0 3.4 0"/></svg>',
  back: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"><path d="M15 18l-6-6 6-6"/></svg>',
};

const NOTIF_META = {
  zam:     { icon: '🔺', cls: 'zam',     label: 'Zam' },
  firsat:  { icon: '💸', cls: 'firsat',  label: 'Fırsat' },
  dus:     { icon: '📉', cls: 'dus',     label: 'İndirim' },
  skt:     { icon: '⏰', cls: 'skt',     label: 'Son Kullanma' },
};

function spark(series, color) {
  const pts = series.filter(d => d.price != null);
  if (pts.length < 2) return '';
  const w = 300, h = 56;
  const min = Math.min(...pts.map(d => d.price));
  const max = Math.max(...pts.map(d => d.price));
  const rng = (max - min) || 1;
  const step = w / (pts.length - 1);
  const xy = pts.map((d, i) => [i * step, h - 6 - ((d.price - min) / rng) * (h - 12)]);
  const line = xy.map(p => p[0].toFixed(1) + ',' + p[1].toFixed(1)).join(' ');
  const area = '0,' + h + ' ' + line + ' ' + w + ',' + h;
  return '<svg class="spark" viewBox="0 0 ' + w + ' ' + h + '" preserveAspectRatio="none">' +
    '<polygon points="' + area + '" fill="rgba(14,159,91,.12)"/>' +
    '<polyline points="' + line + '" fill="none" stroke="' + (color || '#0e9f5b') + '" stroke-width="2.5" stroke-linecap="round"/></svg>';
}

// ---------- API ----------
async function api(path, body) {
  const res = await fetch(path, body ? {
    method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body),
  } : undefined);
  const data = await res.json();
  if (!res.ok) throw new Error(data.error || 'Bir şeyler ters gitti');
  return data;
}
async function refresh() {
  const d = await api('/api/bootstrap?userId=' + uid);
  Object.assign(state, d);
  render();
}

// ---------- toast ----------
function toast(msg, green) {
  const el = document.createElement('div');
  el.className = 'toast-item' + (green ? ' green' : '');
  el.textContent = msg;
  document.getElementById('toast').appendChild(el);
  setTimeout(() => el.remove(), 2600);
}

// ---------- modal ----------
function openModal(html) {
  document.getElementById('modal-root').innerHTML =
    '<div class="modal-back" onclick="if(event.target===this)closeModal()"><div class="modal">' + html + '</div></div>';
}
function closeModal() { document.getElementById('modal-root').innerHTML = ''; }

// ---------- üst bar & alt menü ----------
function renderTop() {
  const zamSay = state.notifications.filter(n => n.type === 'zam' || n.type === 'skt' || n.type === 'dus').length;
  document.getElementById('topbar').innerHTML =
    '<div class="row">' +
      '<div class="brand">🛒 C-C-Market</div>' +
      '<div class="top-actions">' +
        '<a class="chip" href="#/kur" title="Telefonuma kur">📲</a>' +
        '<div class="chip" onclick="paylas()" title="Uygulamayı paylaş" style="cursor:pointer">📤</div>' +
        '<div class="chip">' + ICON.star + ' ' + (state.user ? state.user.points : 0) + ' puan</div>' +
        '<div class="chip bell" onclick="go(\'#\')">' + ICON.bell +
          (zamSay ? '<span class="cnt">' + zamSay + '</span>' : '') +
        '</div>' +
      '</div>' +
    '</div>';
}
function renderNav() {
  const r = location.hash.replace(/^#/, '') || '/';
  const act = r === '/' ? 'home' : r.startsWith('/okut') ? 'okut' : r.startsWith('/urun') ? 'okut' : r.startsWith('/fiyatlar') ? 'fiyatlar' : r.startsWith('/puan') ? 'puan' : '';
  document.getElementById('bottomnav').innerHTML =
    '<a href="#/" class="' + (act === 'home' ? 'active' : '') + '">' + ICON.home + 'Ana Sayfa</a>' +
    '<a href="#/okut" class="scan-btn ' + (act === 'okut' ? 'active' : '') + '">' + ICON.scan + 'Okut</a>' +
    '<a href="#/fiyatlar" class="' + (act === 'fiyatlar' ? 'active' : '') + '">' + ICON.tag + 'Fiyatlar</a>' +
    '<a href="#/puan" class="' + (act === 'puan' ? 'active' : '') + '">' + ICON.star + 'Puan &amp; Fiş</a>';
}
function go(h) { location.hash = h; }

// ---------- ana sayfa ----------
function viewHome() {
  const n = state.notifications;
  const skt = n.filter(x => x.type === 'skt');
  const zam = n.filter(x => x.type === 'zam');
  const frs = n.filter(x => x.type === 'firsat');
  const dus = n.filter(x => x.type === 'dus');

  let html = locationCard();

  html += '<a class="card" style="display:block;text-decoration:none;color:inherit" href="#/kur">' +
    '<div class="rowflex"><div style="font-size:20px">📲</div><div class="grow">' +
    '<b>Telefonuma kur</b><div class="muted">ikonu ana ekrana ekle, gerçek uygulama gibi aç</div></div>' +
    '<span class="pill green">ücretsiz</span></div></a>';

  html += '<div class="stats">' +
    '<div class="stat"><div class="v">' + state.pantry.length + '</div><div class="l">Dolabımdaki ürün</div></div>' +
    '<div class="stat"><div class="v">' + (frs.length + dus.length + state.drops.length) + '</div><div class="l">Fırsat / indirim</div></div>' +
    '<div class="stat"><div class="v">' + (state.user ? state.user.points : 0) + '</div><div class="l">Puanım</div></div>' +
  '</div>';

  html += '<h2 class="sec">🔔 Bildirimler <a class="more" href="#/okut">Ürün okut →</a></h2>';
  if (!n.length) {
    html += '<div class="empty">Şu an bildirim yok.<br>İlk alışverişini kaydet, zam ve fırsatlardan haberdar ol!</div>';
  } else {
    for (const x of n) {
      const m = NOTIF_META[x.type];
      html += '<a class="notif ' + m.cls + '" style="text-decoration:none;color:inherit" href="#/urun/' + productBarcode(x.productId) + '">' +
        '<div class="ic">' + m.icon + '</div><div class="grow"><b>' + m.label + ' — ' + esc(x.title) + '</b><span>' + esc(x.text) + '</span></div>' +
      '</a>';
    }
  }

  html += '<h2 class="sec">📉 Piyasada düşüşler <span class="muted" style="font-weight:600">tüm kullanıcılara bildirilir</span></h2>';
  if (!state.drops.length) {
    html += '<div class="empty">Son 48 saatte düşüş yok.</div>';
  } else {
    for (const x of state.drops) {
      const prod = state.products.find(p => p.id === x.productId);
      html += '<a class="notif dus" style="text-decoration:none;color:inherit" href="#/urun/' + (prod ? prod.barcode : '') + '">' +
        '<div class="ic">📉</div><div class="grow"><b>İndirim — ' + esc(prod ? prod.name : '') + '</b>' +
        '<span>' + esc(x.storeName) + ' (' + esc(x.area) + ')’de <b>' + TL(x.neu) + '</b>’ye düştü — ' +
        TL(x.old) + '’den %' + String(x.pct).replace('.', ',') + ' indirim</span></div></a>';
    }
  }

  html += '<h2 class="sec">🗄️ Dolabım <span class="muted" style="font-weight:600">tahmini SKT takibi</span></h2>';
  if (!state.pantry.length) {
    html += '<div class="empty">Henüz ürün kaydın yok.<br>Marketten gelen ürünlerin barkodunu okut, son kullanma takibi başlasın.</div>';
  } else {
    for (const p of state.pantry.slice(0, 6)) {
      const pct = Math.max(0, Math.min(100, Math.round(100 - (p.daysLeft / p.product.shelf) * 100)));
      const cls = p.daysLeft < 0 ? 'bad' : p.daysLeft <= 30 ? 'warn' : '';
      html += '<div class="pantry-item">' +
        '<div class="em">' + p.product.emoji + '</div><div class="grow">' +
          '<div style="font-weight:700;font-size:13.5px">' + esc(p.product.name) + '</div>' +
          '<div class="muted">' + esc(p.store.name) + ' • ' + fmtDate(p.expiry) + ' e kadar • ' +
            (p.daysLeft < 0 ? '<b style="color:var(--red)">tarih geçti</b>' : '≈' + p.daysLeft + ' gün kaldı') + '</div>' +
          '<div class="bar"><i class="' + cls + '" style="width:' + pct + '%"></i></div>' +
        '</div>' +
      '</div>';
    }
  }

  html += '<h2 class="sec">🧑‍🤝‍🧑 Topluluk neler görüyor?</h2>';
  for (const c of state.community.slice(0, 5)) {
    html += '<div class="feed-item"><div class="av">' + esc(c.userName.slice(0, 1)) + '</div><div class="grow">' +
      '<b>' + esc(c.userName) + '</b> ' + esc(c.storeName) + ' (' + esc(c.storeArea) + ')’de <b>' + esc(c.productName) + '</b> ' +
      (c.check ? 'gördü' : 'aldı') + ' — ' + TL(c.price) + '</div><div class="muted">' + agoTR(c.date) + '</div></div>';
  }
  return html;
}
function productBarcode(pid) {
  const p = state.products.find(x => x.id === pid);
  return p ? p.barcode : '';
}

// ---------- konum (otomatik, gerçek adres) ----------
function userLocation() { return (state.user && state.user.location) || null; }

async function reverseGeocode(lat, lng) {
  try {
    const r = await fetch('https://nominatim.openstreetmap.org/reverse?lat=' + lat + '&lon=' + lng + '&format=json&accept-language=tr', { headers: { 'Accept': 'application/json' } });
    if (r.ok) { const j = await r.json(); if (j && j.display_name) return j.display_name; }
  } catch (e) {}
  try {
    const r = await fetch('https://api.bigdatacloud.net/data/reverse-geocode-client?latitude=' + lat + '&longitude=' + lng + '&localityLanguage=tr');
    if (r.ok) { const j = await r.json(); const p = [j.neighbourhood, j.city, j.principalSubdivision, j.countryName].filter(Boolean); if (p.length) return p.join(', '); }
  } catch (e) {}
  return '';
}
async function sendLocation(lat, lng) {
  try {
    toast('Adres bulunuyor…');
    let address = '';
    try { address = await reverseGeocode(lat, lng); } catch (e) {}
    const r = await api('/api/location', { userId: uid, lat, lng, address });
    toast('Konum alındı → ' + (address || r.location.storeName), true);
    await refresh();
  } catch (e) { toast(e.message); }
}
function getLocation() {
  if (!navigator.geolocation) { toast('Tarayıcın konum servisi yok'); return; }
  toast('Konum alınıyor…');
  navigator.geolocation.getCurrentPosition(
    pos => sendLocation(pos.coords.latitude, pos.coords.longitude),
    err => toast('Konum alınamadı: ' + err.message),
    { enableHighAccuracy: true, timeout: 10000 }
  );
}
function locationCard() {
  const loc = userLocation();
  if (loc) {
    const adr = loc.address || (loc.storeName + ' (' + loc.district + ')');
    return '<div class="card loc-card"><div class="rowflex">' +
      '<div style="font-size:22px">📍</div><div class="grow">' +
      '<b>' + esc(adr) + '</b>' +
      '<div class="muted">eşleşen market: ' + esc(loc.storeName) + ' • ' + loc.distanceM + ' m • kayıtların otomatik buraya işaretlenir</div>' +
      '</div><button class="btn ghost sm" onclick="getLocation()">Yenile</button></div></div>';
  }
  return '<div class="card loc-card"><div class="rowflex">' +
    '<div style="font-size:22px">📍</div><div class="grow">' +
    '<b>Konumunu aç</b><div class="muted">marketteyken konumunu ver; gerçek adresin ve olduğun market otomatik bulunsun</div>' +
    '</div></div>' +
    '<div class="rowflex" style="margin-top:10px">' +
    '<button class="btn primary sm" style="flex:1" onclick="getLocation()">Konumumu Kullan</button>' +
    '</div></div>';
}

// ---------- barkod okutma ----------
let scanStream = null, scanTimer = null, scanning = false;

function viewScan() {
  const codes = state.products.slice(0, 5).map(p => p.barcode).join(', ');
  return locationCard() +
  '<div class="scan-box">' +
    '<h2 style="font-size:17px">📷 Ürün Okut</h2>' +
    '<p class="muted" style="margin-top:4px">Barkodu kameraya göster; fiyatları, son aldığın fiyatı ve piyasadaki en ucuz yeri anında gör.</p>' +
    '<div class="scan-frame"><video id="scanvideo" playsinline muted></video>' +
      '<div class="reticle"></div>' +
      '<div class="placeholder" id="scanplaceholder">Kamera kapalı<br><br><button class="btn primary sm" onclick="startScan()">Kamerayı Aç</button></div>' +
    '</div>' +
    '<div class="rowflex">' +
      '<input id="manualCode" placeholder="Barkod yazarak da arayabilirsin" inputmode="numeric">' +
      '<button class="btn primary sm" style="flex:none" onclick="manualGo()">Ara</button>' +
    '</div>' +
    '<div class="quick-codes">' +
      '<div class="muted" style="width:100%">Hızlı deneme (örnek barkodlar):</div>' +
      state.products.map(p => '<button onclick="go(\'#/urun/' + p.barcode + '\')">' + p.emoji + ' ' + esc(p.name.split(' ')[0]) + '</button>').join('') +
    '</div>' +
  '</div>';
}

async function startScan() {
  if (!('BarcodeDetector' in window)) {
    toast('Tarayıcın barkod okuyamıyor — manuel arama kullan');
    return;
  }
  try {
    const det = new BarcodeDetector({ formats: ['ean_13', 'ean_8', 'code_128', 'upc_a', 'qr_code'] });
    const stream = await navigator.mediaDevices.getUserMedia({ video: { facingMode: 'environment' } });
    scanStream = stream;
    const video = document.getElementById('scanvideo');
    if (!video) { stream.getTracks().forEach(t => t.stop()); return; }
    video.srcObject = stream;
    await video.play();
    const ph = document.getElementById('scanplaceholder');
    if (ph) ph.style.display = 'none';
    scanning = true;
    const tick = async () => {
      if (!scanning) return;
      try {
        const codes = await det.detect(video);
        if (codes && codes.length) {
          const bc = codes[0].rawValue;
          stopScan();
          toast('Okundu: ' + bc, true);
          go('#/urun/' + encodeURIComponent(bc));
          return;
        }
      } catch (e) { /* yoksay */ }
      scanTimer = setTimeout(tick, 350);
    };
    tick();
  } catch (e) {
    toast('Kamera açılamadı: ' + e.message);
  }
}
function stopScan() {
  scanning = false;
  if (scanTimer) clearTimeout(scanTimer);
  if (scanStream) { scanStream.getTracks().forEach(t => t.stop()); scanStream = null; }
}
function manualGo() {
  const v = document.getElementById('manualCode').value.trim();
  if (v) go('#/urun/' + encodeURIComponent(v));
}

// ---------- ürün detayı ----------
async function lookupBarcode(barcode) {
  try {
    const r = await fetch('https://world.openfoodfacts.org/api/v2/product/' + encodeURIComponent(barcode) + '.json', { headers: { 'Accept': 'application/json' } });
    if (!r.ok) return null;
    const j = await r.json();
    if (!j || j.status !== 1 || !j.product) return null;
    const p = j.product;
    return {
      barcode: barcode,
      name: p.product_name_tr || p.product_name || p.generic_name || ('Ürün ' + barcode),
      cat: (p.categories || '').split(',')[0] || 'Market',
      emoji: '🛒',
      image: p.image_front_small_url || p.image_front_url || '',
      brand: p.brands || ''
    };
  } catch (e) { return null; }
}
async function addProduct(info) { return api('/api/product', info); }

async function viewProduct(barcode) {
  let d;
  try {
    d = await api('/api/product/' + encodeURIComponent(barcode) + '?userId=' + uid);
  } catch (e) {
    const info = await lookupBarcode(barcode);
    if (info) {
      try { await addProduct(info); } catch (e2) {}
      try {
        d = await api('/api/product/' + encodeURIComponent(barcode) + '?userId=' + uid);
      } catch (e3) {
        return '<a class="backlink" onclick="go(\'#/okut\')">' + ICON.back + ' Okut</a>' +
          '<div class="empty">😕 ' + esc(e3.message) + '</div>';
      }
    } else {
      return manualProductHtml(barcode);
    }
  }
  state.detail = d;
  const p = d.product;
  const resim = p.image ? '<img src="' + esc(p.image) + '" alt="" style="width:54px;height:54px;object-fit:contain;border-radius:10px">' : '';
  let html = '<a class="backlink" onclick="go(\'#/okut\')">' + ICON.back + ' Okut</a>' +
    '<div class="card">' +
      '<div class="rowflex"><div style="display:flex;align-items:center;gap:10px">' + resim +
      '<div class="big-emoji" style="text-align:left">' + (p.emoji || '🛒') + '</div></div>' +
      '<div class="grow"><div style="font-size:17px;font-weight:800">' + esc(p.name) + '</div>' +
      '<div class="muted">' + esc(p.cat || '') + ' • barkod: ' + esc(p.barcode) + ' • son 60 günde ' + d.buys + ' kişi aldı</div></div></div>';

  const fiyat = (d.prices && d.prices.length) ? d.prices[0].price : null;
  if (d.lastPaid) {
    html += '<div class="lastpaid">🧾 <b>Son aldığın fiyat:</b> ' + TL(d.lastPaid.price) +
      ' — ' + esc(d.lastPaid.storeName) + ', ' + fmtDate(d.lastPaid.date) + ' (' + agoTR(d.lastPaid.date) + ')</div>';
  } else if (fiyat != null) {
    html += '<div class="lastpaid">🏷️ <b>Güncel fiyat:</b> ' + TL(fiyat) + ' — ' + esc(d.prices[0].storeName) + '</div>';
  } else {
    html += '<div class="muted" style="margin:12px 0">Bu üründe henüz fiyat kaydı yok. İlk fiyayı sen gir!</div>';
  }

  const loc = userLocation();
  if (loc) {
    html += '<div class="lastpaid loc-band">📍 Kayıt konumu: <b>' + esc(loc.address || loc.storeName) +
      '</b> — satın alma kaydın otomatik buraya işaretlenecek</div>';
  }

  html += '<div class="rowflex" style="margin-top:6px;gap:10px">' +
    '<button class="btn primary" style="flex:2" onclick="quickBuy(\'' + p.barcode + '\')">✅ Aldım</button>' +
    '<button class="btn ghost" style="flex:1" onclick="almadim()">Almadım</button>' +
    '</div>' +
    '<div class="rowflex" style="margin-top:8px;gap:10px">' +
    '<button class="btn ghost sm" style="flex:1" onclick="openPurchase(\'' + p.barcode + '\')">Detaylı kayıt</button>' +
    '<button class="btn ghost sm" style="flex:1" onclick="openCheck(\'' + p.barcode + '\')">📣 Fiyatı bildir (+2)</button>' +
    '</div></div>';

  html += '<h2 class="sec">🏪 Marketlere göre fiyatlar</h2><div class="card" style="padding-top:6px">';
  for (const x of d.prices) {
    const isCheap = x.storeId === d.cheapestId;
    let deltaHtml = '';
    if (x.delta != null) {
      const cls = x.delta <= -1 ? 'down' : x.delta >= 1 ? 'up' : 'flat';
      const txt = x.delta <= -1 ? '▼ ' + TL(-x.delta) + ' ucuz' : x.delta >= 1 ? '▲ ' + TL(x.delta) + ' zam' : '— aynı';
      deltaHtml = '<div class="delta ' + cls + '">son aldığın fiyata göre ' + txt + '</div>';
    }
    html += '<div class="price-row">' +
      '<div class="grow"><div style="font-weight:700;font-size:14px">' + esc(x.storeName) +
        (isCheap ? ' <span class="cheapest-tag">EN UCUZ</span>' : '') + '</div>' +
        '<div class="muted">' + esc(x.area) + (x.type === 'bakkal' ? ' • bakkal' : '') + ' • ' + fmtDate(x.date) + '</div>' +
        deltaHtml + '</div>' +
      '<div style="text-align:right"><div class="p">' + TL(x.price) + '</div>' +
      '<button class="btn sm ghost" onclick="openPurchase(\'' + p.barcode + '\',\'' + x.storeId + '\',' + x.price + ')">Aldım</button></div>' +
    '</div>';
  }
  html += '</div>';

  html += '<h2 class="sec">📈 Topluluk en ucuz fiyatı (30 gün)</h2><div class="card">' +
    spark(d.series) + '<div class="muted">Grafik, tüm kullanıcıların gördüğü en düşük fiyatın günlük seyridir.</div></div>';
  return html;
}

// tek dokunuşla satın alma: ürünü otomatik olarak sisteme ekler
async function quickBuy(barcode) {
  const d = state.detail;
  if (!d) { go('#/urun/' + barcode); return; }
  const loc = userLocation();
  const storeId = (loc && loc.storeId) || (d.prices[0] && d.prices[0].storeId) || (state.stores[0] && state.stores[0].id);
  const price = (d.prices && d.prices.length) ? d.prices[0].price : null;
  if (price == null) { openPurchase(barcode, storeId); return; }
  try {
    const r = await api('/api/purchase', { userId: uid, barcode, storeId, price, qty: 1, date: new Date().toISOString().slice(0, 10), location: loc });
    toast('Sisteme eklendi! +' + r.earned + ' puan 🎉', true);
    await refresh();
    go('#/urun/' + barcode);
  } catch (e) { toast(e.message); }
}
function almadim() { toast('İşaretlendi: almadın'); go('#/okut'); }

// bilinmeyen barkod: isim yazarak sisteme ekle
function manualProductHtml(barcode) {
  return '<a class="backlink" onclick="go(\'#/okut\')">' + ICON.back + ' Okut</a>' +
    '<div class="card"><h2 style="font-size:17px">Yeni ürün ekle</h2>' +
    '<p class="muted" style="margin:6px 0 12px">Bu barkod (' + esc(barcode) + ') veritabanında yok. İsim yazıp sisteme ekle; sonra <b>Aldım</b> de.</p>' +
    '<div class="field"><label>Ürün adı</label><input id="np-name" placeholder="örn. Sarelle Beyaz Peynir 250 g"></div>' +
    '<div class="field"><label>Kategori</label><input id="np-cat" placeholder="örn. Peynir"></div>' +
    '<div class="actions"><button class="btn ghost" onclick="go(\'#/okut\')">Vazgeç</button>' +
    '<button class="btn primary" onclick="saveNewProduct(\'' + barcode + '\')">Ekle ve devam et</button></div></div>';
}
async function saveNewProduct(barcode) {
  const name = document.getElementById('np-name').value.trim();
  if (!name) { toast('Ürün adı gerekli'); return; }
  const cat = document.getElementById('np-cat').value.trim() || 'Market';
  try {
    await addProduct({ barcode, name, cat, emoji: '🛒' });
    toast('Ürün eklendi 🎉', true);
    await refresh();
    go('#/urun/' + barcode);
  } catch (e) { toast(e.message); }
}

// satın alma modalı
function openPurchase(barcode, storeId, price) {
  const d = state.detail;
  if (!d) { go('#/urun/' + barcode); return; }
  const p = d.product;
  const loc = userLocation();
  const defStore = storeId || (loc && loc.storeId) || (d.prices[0] && d.prices[0].storeId);
  const defRow = d.prices.find(x => x.storeId === defStore) || d.prices[0];
  const opts = d.prices.map(x =>
    '<option value="' + x.storeId + '" ' + (x.storeId === defStore ? 'selected' : '') + '>' +
    esc(x.storeName) + ' — ' + TL(x.price) + '</option>').join('');
  openModal(
    '<h3>🛍️ Satın alma kaydı</h3><div class="sub">' + esc(p.name) + '</div>' +
    '<div class="field"><label>Market</label><select id="pb-store">' + opts + '</select></div>' +
    '<div class="field"><label>Fiyat (₺)</label><input id="pb-price" type="number" step="0.01" min="0" value="' + (price != null ? price : (defRow ? defRow.price : '')) + '"></div>' +
    '<div class="field"><label>Adet</label><input id="pb-qty" type="number" min="1" value="1"></div>' +
    '<div class="field"><label>Tarih</label><input id="pb-date" type="date" value="' + new Date().toISOString().slice(0, 10) + '"></div>' +
    '<div class="muted" style="margin-bottom:10px">Kayıt +2 puan kazandırır ve son kullanma takibine ürünü ekler.</div>' +
    '<div class="actions"><button class="btn ghost" onclick="closeModal()">Vazgeç</button>' +
    '<button class="btn primary" onclick="submitPurchase(\'' + p.barcode + '\')">Kaydet</button></div>'
  );
}
async function submitPurchase(barcode) {
  const body = {
    userId: uid, barcode,
    storeId: document.getElementById('pb-store').value,
    price: parseFloat(document.getElementById('pb-price').value),
    qty: parseInt(document.getElementById('pb-qty').value, 10) || 1,
    date: document.getElementById('pb-date').value,
    location: userLocation(),
  };
  try {
    const r = await api('/api/purchase', body);
    closeModal();
    toast('Kaydedildi! +' + r.earned + ' puan 🎉', true);
    await refresh();
    go('#/urun/' + barcode);
  } catch (e) { toast(e.message); }
}

// fiyat bildirme modalı
function openCheck(barcode) {
  const d = state.detail;
  const p = d.product;
  const loc = userLocation();
  const defStore = (loc && loc.storeId) || (d.prices[0] && d.prices[0].storeId);
  const opts = d.prices.map(x => '<option value="' + x.storeId + '" ' + (x.storeId === defStore ? 'selected' : '') + '>' + esc(x.storeName) + '</option>').join('');
  openModal(
    '<h3>📣 Fiyatı bildir</h3><div class="sub">' + esc(p.name) + ' — gördüğün fiyatı toplulukla paylaş, +2 puan kazan.</div>' +
    '<div class="field"><label>Market</label><select id="pc-store">' + opts + '</select></div>' +
    '<div class="field"><label>Fiyat (₺)</label><input id="pc-price" type="number" step="0.01" min="0" placeholder="ör. 89.75"></div>' +
    '<div class="actions"><button class="btn ghost" onclick="closeModal()">Vazgeç</button>' +
    '<button class="btn primary" onclick="submitCheck(\'' + p.barcode + '\')">Gönder</button></div>'
  );
}
async function submitCheck(barcode) {
  try {
    const r = await api('/api/price-check', {
      userId: uid, barcode,
      storeId: document.getElementById('pc-store').value,
      price: parseFloat(document.getElementById('pc-price').value),
      location: userLocation(),
    });
    closeModal();
    toast('Fiyat bildirildi! +' + r.earned + ' puan', true);
    await refresh();
    go('#/urun/' + barcode);
  } catch (e) { toast(e.message); }
}

// ---------- fiyatlar / topluluk ----------
async function viewPrices() {
  let html = '<div class="card"><h2 style="font-size:16px;margin-bottom:4px">🏷️ Piyasa İzle</h2>' +
    '<div class="muted">Tüm ürünler için topluluğun gördüğü en ucuz market ve fiyat seyri.</div></div>';
  for (const p of state.products) {
    let d;
    try { d = await api('/api/product/' + p.barcode + '?userId=' + uid); } catch (e) { continue; }
    const cheapest = d.prices[0];
    html += '<a class="prod-card" style="display:block;text-decoration:none;color:inherit" href="#/urun/' + p.barcode + '">' +
      '<div class="rowflex"><div style="font-size:26px">' + p.emoji + '</div><div class="grow">' +
      '<div style="font-weight:800;font-size:14.5px">' + esc(p.name) + '</div>' +
      '<div class="muted">en ucuz: <b style="color:var(--green-d)">' + esc(cheapest.storeName) + '</b></div></div>' +
      '<div style="text-align:right"><div style="font-weight:800;font-size:16px">' + TL(cheapest.price) + '</div>' +
      '<div class="muted">' + d.buys + ' alışveriş</div></div></div>' +
      spark(d.series) +
    '</a>';
  }
  html += '<h2 class="sec">🧑‍🤝‍🧑 Topluluk akışı</h2>';
  for (const c of state.community) {
    html += '<div class="feed-item"><div class="av">' + esc(c.userName.slice(0, 1)) + '</div><div class="grow">' +
      '<b>' + esc(c.userName) + '</b> ' + esc(c.storeName) + ' (' + esc(c.storeArea) + ')’de <b>' + esc(c.productName) + '</b> ' +
      (c.check ? 'gördü' : 'aldı') + ' — ' + TL(c.price) + '</div><div class="muted">' + agoTR(c.date) + '</div></div>';
  }
  return html;
}

// ---------- puan & fiş ----------
let receiptItems = [];
function viewPuan() {
  const u = state.user;
  let html = '<div class="points-hero"><div class="muted" style="color:#cdeed9">Toplam puanın</div>' +
    '<div class="v">' + u.points + ' <span style="font-size:15px;font-weight:700">puan</span></div>' +
    '<div class="muted" style="color:#cdeed9;margin-top:4px">Fiş okut, fiyat bildir, puan biriktir; marketlerden hediye çekleri kazan!</div></div>';

  html += '<h2 class="sec">🎟️ Hediye çeklerin</h2>';
  if (!state.coupons.length) {
    html += '<div class="empty">Henüz çek yok. Her 100 market puanı = 10 ₺ hediye çeki.</div>';
  } else {
    for (const c of state.coupons) {
      html += '<div class="coupon"><div style="font-size:22px">🎟️</div><div class="grow">' +
        '<b>' + esc(c.storeName) + ' hediye çeki</b><div class="muted">Sadakattan kazanıldı</div></div>' +
        '<div class="amt">' + TL(c.amount) + '</div></div>';
    }
  }

  html += '<h2 class="sec">🏪 Market sadakatin <span class="muted" style="font-weight:600">en çok alışveriş yaptığın market ödüllenir</span></h2><div class="card">';
  const sp = u.storePoints || {};
  const rows = state.stores.map(s => ({ s, v: sp[s.id] || 0 })).sort((a, b) => b.v - a.v);
  for (const r of rows) {
    const pct = Math.min(100, Math.round((r.v % 100) * 100 / 100));
    html += '<div class="loyalty"><div class="top"><span>' + esc(r.s.name) + '</span>' +
      '<span class="muted">' + r.v + ' puan ' + (r.v >= 100 ? '• çek kazanıldı 🎟️' : '• sonraki çeke %' + pct) + '</span></div>' +
      '<div class="bar"><i style="width:' + pct + '%"></i></div></div>';
  }
  html += '</div>';

  html += '<h2 class="sec">🧾 Fiş okut</h2>' +
    '<div class="card">' +
      '<div class="field"><label>Market</label><select id="rc-store">' +
        state.stores.map(s => '<option value="' + s.id + '" ' + (userLocation() && userLocation().storeId === s.id ? 'selected' : '') + '>' + esc(s.name) + '</option>').join('') + '</select></div>' +
      '<div id="rc-items"></div>' +
      '<button class="btn ghost sm" onclick="addReceiptItem()" style="margin-bottom:10px">+ Ürün ekle</button>' +
      '<div class="muted" style="margin-bottom:10px">Fiş = 10 puan + ürün başına 2 puan. Dolabına da eklenir.</div>' +
      '<button class="btn primary" onclick="submitReceipt()">Fişi Okut 🧾</button>' +
    '</div>';
  return html;
}

function addReceiptItem() {
  receiptItems.push({ barcode: '', qty: 1, price: '' });
  renderReceiptItems();
}
function renderReceiptItems() {
  const box = document.getElementById('rc-items');
  if (!box) return;
  box.innerHTML = receiptItems.map((it, i) =>
    '<div class="receipt-item">' +
      '<select onchange="receiptItems[' + i + '].barcode=this.value">' +
        '<option value="">Ürün seç…</option>' +
        state.products.map(p => '<option value="' + p.barcode + '" ' + (it.barcode === p.barcode ? 'selected' : '') + '>' + p.emoji + ' ' + esc(p.name) + '</option>').join('') +
      '</select>' +
      '<input class="qty" type="number" min="1" value="' + it.qty + '" onchange="receiptItems[' + i + '].qty=parseInt(this.value)||1">' +
      '<input class="prc" type="number" step="0.01" min="0" placeholder="₺" value="' + it.price + '" onchange="receiptItems[' + i + '].price=this.value">' +
      '<button class="rm" onclick="receiptItems.splice(' + i + ',1);renderReceiptItems()">×</button>' +
    '</div>').join('');
}
async function submitReceipt() {
  const items = receiptItems.filter(x => x.barcode).map(x => ({
    barcode: x.barcode, qty: parseInt(x.qty, 10) || 1,
    price: x.price === '' ? 0 : parseFloat(x.price),
  }));
  if (!items.length) { toast('Önce ürün ekle'); return; }
  try {
    const r = await api('/api/receipt', { userId: uid, storeId: document.getElementById('rc-store').value, items, location: userLocation() });
    receiptItems = [];
    toast('Fiş okutuldu! +' + r.earned + ' puan 🎉 Toplam ' + TL(r.total), true);
    await refresh();
    go('#/puan');
  } catch (e) { toast(e.message); }
}

// ---------- kurulum rehberi & paylaşım ----------
function copyTo(t) {
  if (navigator.clipboard && navigator.clipboard.writeText) {
    navigator.clipboard.writeText(t).then(() => toast('Kopyalandı 📋', true)).catch(() => toast(t));
  } else {
    const ta = document.createElement('textarea');
    ta.value = t; document.body.appendChild(ta); ta.select();
    try { document.execCommand('copy'); toast('Kopyalandı 📋', true); } catch (e) { toast(t); }
    ta.remove();
  }
}
function paylas() {
  const url = SITE_URL || location.origin;
  const text = '🛒 C-C-Market — market fiyatlarını takip et, barkod okut, puan kazan!';
  if (navigator.share) {
    navigator.share({ title: 'C-C-Market', text, url }).catch(() => {});
  } else {
    copyTo(url);
  }
}
function paylasSosyal() {
  const url = encodeURIComponent(SITE_URL || location.origin);
  const text = encodeURIComponent('🛒 C-C-Market — market fiyatlarını takip et, barkod okut, puan kazan!');
  return '<div class="rowflex" style="gap:8px;margin:10px 0">' +
    '<a class="btn ghost sm" style="flex:1" target="_blank" rel="noopener" href="https://wa.me/?text=' + text + '%20' + url + '">WhatsApp</a>' +
    '<a class="btn ghost sm" style="flex:1" target="_blank" rel="noopener" href="https://t.me/share/url?url=' + url + '&text=' + text + '">Telegram</a>' +
    '<a class="btn ghost sm" style="flex:1" target="_blank" rel="noopener" href="https://twitter.com/intent/tweet?text=' + text + '&url=' + url + '">X</a>' +
    '</div>';
}
function copyLink() {
  copyTo(SITE_URL || location.origin);
}
async function sifirla() {
  if (!confirm('Örnek ürün, fiyat ve geçmiş silinsin mi? Artık kendi gerçek kayıtlarınla çalışacaksın.')) return;
  try {
    await api('/api/reset', {});
    toast('Veriler temizlendi — gerçek kullanıma geçildi', true);
    await refresh();
  } catch (e) { toast(e.message); }
}
function viewKur() {
  return '<a class="backlink" onclick="go(\'#/\')">' + ICON.back + ' Ana Sayfa</a>' +
    '<div class="card"><h2 style="font-size:17px">📲 Telefonuma kur</h2>' +
    '<p class="muted" style="margin-top:4px">C-C-Market, App Store / Play Store gerektirmeyen bir web uygulaması (PWA). Bağlantıyı <b>telefon tarayıcısında</b> aç ve aşağıdaki adımla ana ekrana ekle — ikonla gerçek uygulama gibi açılır.</p></div>' +
    '<div class="card"><h3 style="font-size:14.5px;margin-bottom:8px">🤖 Android (Chrome)</h3>' +
    '<ol class="steps"><li>Telefonda <b>Chrome</b> ile bu siteyi aç</li>' +
    '<li>Sağ üstteki <b>⋮ menü</b>ye dokun</li>' +
    '<li><b>“Ana ekrana ekle”</b> / “Uygulama kur” seçeneğini seç</li>' +
    '<li>Onayla — ana ekranda 🛒 ikonu belirsin</li></ol></div>' +
    '<div class="card"><h3 style="font-size:14.5px;margin-bottom:8px">🍎 iPhone (Safari)</h3>' +
    '<ol class="steps"><li>Telefonda <b>Safari</b> ile bu siteyi aç</li>' +
    '<li>Alttaki <b>Paylaş</b> butonuna dokun</li>' +
    '<li><b>“Ana Ekrana Ekle”</b> seçeneğini seç</li>' +
    '<li>“Ekle” de — 🛒 ikonu ana ekrana gelsin</li></ol></div>' +
    '<button class="btn primary" onclick="paylas()">📤 Uygulamayı paylaş</button>' +
    paylasSosyal() +
    '<button class="btn ghost" onclick="copyLink()">🔗 Bağlantıyı kopyala</button>' +
    '<button class="btn warn" onclick="sifirla()">🗑️ Örnek verileri temizle, gerçek kullanıma başla</button>' +
    '<div class="card" style="margin-top:12px"><h3 style="font-size:14.5px;margin-bottom:6px">💻 Bu sürüm nasıl çalışır?</h3>' +
    '<p class="muted">Bu ekran <b>IntelliJ IDEA</b> ile çalıştırdığın Java sürümüne aittir (adımlar: KURULUM.md). Programı çalıştırınca tarayıcı otomatik olarak <b>http://localhost:3000</b> adresini açar.</p></div>';
}

// ---------- yönlendirme ----------
async function render() {
  stopScan();
  const r = location.hash.replace(/^#/, '') || '/';
  renderTop(); renderNav();
  const view = document.getElementById('view');
  if (r === '/' || r === '') {
    view.innerHTML = viewHome();
  } else if (r === '/okut') {
    view.innerHTML = viewScan();
  } else if (r.startsWith('/urun/')) {
    const bc = decodeURIComponent(r.split('/')[2] || '');
    view.innerHTML = '<div class="empty">Yükleniyor…</div>';
    view.innerHTML = await viewProduct(bc);
  } else if (r === '/fiyatlar') {
    view.innerHTML = '<div class="empty">Yükleniyor…</div>';
    view.innerHTML = await viewPrices();
  } else if (r === '/puan') {
    view.innerHTML = viewPuan();
    if (!receiptItems.length) addReceiptItem();
  } else if (r === '/kur') {
    view.innerHTML = viewKur();
  } else {
    view.innerHTML = viewHome();
  }
}

window.addEventListener('hashchange', render);
window.addEventListener('beforeunload', stopScan);

// başlat
(async () => {
  try {
    await refresh();
  } catch (e) {
    document.getElementById('view').innerHTML =
      '<div class="empty">Sunucuya ulaşılamadı.<br><br><button class="btn primary sm" onclick="location.reload()">Tekrar dene</button></div>';
  }
})();