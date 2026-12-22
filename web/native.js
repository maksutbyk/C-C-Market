(function () {
  'use strict';

  var APP_LINK = 'https://github.com/KULLANICI_ADI/C-C-Market';
  var APK_LINK = 'https://github.com/KULLANICI_ADI/C-C-Market/releases/latest/download/CCMarket.apk';
  var SHARE_TEXT = 'C-C-Market ile market fiyatlarını karşılaştırın, barkod okutup en ucuz marketi bulun.\n\n' +
                   'Uygulama: ' + APP_LINK + '\nAndroid APK: ' + APK_LINK;

  var wakeLock = null;

  function bridge() {
    return (typeof window.AndroidApp !== 'undefined' && window.AndroidApp) ? window.AndroidApp : null;
  }

  function isApp() {
    return !!bridge();
  }

  // Android uygulamasında barkod okuyucuyu açar. Tarayıcıda false döner.
  function scan() {
    var b = bridge();
    if (!b || typeof b.scanBarcode !== 'function') return false;
    b.scanBarcode();
    return true;
  }

  // Barkod okuma açıkken ekranın kapanmamasını sağlar.
  function awake(on) {
    var b = bridge();
    if (b && typeof b.keepAwake === 'function') {
      b.keepAwake(!!on);
      return;
    }
    if (!('wakeLock' in navigator)) return;
    if (on) {
      navigator.wakeLock.request('screen')
        .then(function (lock) { wakeLock = lock; })
        .catch(function () {});
    } else if (wakeLock) {
      wakeLock.release().catch(function () {});
      wakeLock = null;
    }
  }

  // Paylaşım: Android paylaşım menüsü, yoksa tarayıcı paylaşımı, yoksa kopyalama.
  function share(text, title) {
    var b = bridge();
    if (b && typeof b.share === 'function') {
      b.share(String(text));
      return;
    }
    if (navigator.share) {
      navigator.share({ title: title || 'C-C-Market', text: String(text) }).catch(function () {});
      return;
    }
    if (navigator.clipboard && navigator.clipboard.writeText) {
      navigator.clipboard.writeText(String(text)).then(function () {
        alert('Bağlantı kopyalandı.');
      }).catch(function () {
        window.prompt('Bu metni kopyalayın:', String(text));
      });
      return;
    }
    window.prompt('Bu metni kopyalayın:', String(text));
  }

  function shareApp() {
    share(SHARE_TEXT, 'C-C-Market');
  }

  // Metinden sayı çıkarır: "45,90 TL", "1.250,00", "12.5" gibi değerleri anlar.
  function num(v) {
    if (typeof v === 'number') return v;
    if (typeof v !== 'string') return NaN;
    var s = v.replace(/[^\d,.\-]/g, '');
    if (s.indexOf(',') !== -1 && s.indexOf('.') !== -1) {
      s = s.replace(/\./g, '').replace(',', '.');
    } else {
      s = s.replace(',', '.');
    }
    return parseFloat(s);
  }

  // Fiyat kaydından sayıyı alır: price, fiyat veya value alanlarından biri olabilir.
  function priceOf(p) {
    if (p === null || p === undefined) return NaN;
    if (typeof p === 'number' || typeof p === 'string') return num(p);
    var v = p.price !== undefined ? p.price : (p.fiyat !== undefined ? p.fiyat : p.value);
    return num(v);
  }

  function tl(x) {
    return x.toLocaleString('tr-TR', { minimumFractionDigits: 2, maximumFractionDigits: 2 }) + ' ₺';
  }

  // Piyasa özeti: en ucuz, medyan, ortalama, en pahalı ve fark.
  function summary(prices) {
    var list = (prices || [])
      .map(priceOf)
      .filter(function (n) { return isFinite(n) && n > 0; })
      .sort(function (a, b) { return a - b; });
    if (!list.length) return '';

    var n = list.length;
    var min = list[0];
    var max = list[n - 1];
    var avg = list.reduce(function (s, x) { return s + x; }, 0) / n;
    var med = n % 2 ? list[(n - 1) / 2] : (list[n / 2 - 1] + list[n / 2]) / 2;
    var fark = min > 0 ? ((max - min) / min) * 100 : 0;

    function row(label, value) {
      return '<div style="display:flex;justify-content:space-between;padding:6px 0;border-bottom:1px solid #e5e7eb">' +
             '<span>' + label + '</span><b>' + value + '</b></div>';
    }

    return '<section style="background:#fff;border-radius:14px;padding:14px 16px;margin:12px 0;' +
           'box-shadow:0 1px 4px rgba(0,0,0,.08)">' +
           '<h3 style="margin:0 0 6px;font-size:16px">Piyasa özeti</h3>' +
           row('Market sayısı', n) +
           row('En ucuz', tl(min)) +
           row('Medyan', tl(med)) +
           row('Ortalama', tl(avg)) +
           row('En pahalı', tl(max)) +
           row('Fark', '%' + fark.toFixed(1).replace('.', ',')) +
           '</section>';
  }

  // Android uygulaması barkodu bu fonksiyona gönderir.
  function onNativeBarcode(code) {
    var c = String(code || '').replace(/[^0-9A-Za-z]/g, '');
    if (!c) return;
    location.hash = '#/urun/' + encodeURIComponent(c);
  }

  window.CCNative = {
    isApp: isApp,
    scan: scan,
    awake: awake,
    share: share,
    summary: summary,
    shareText: SHARE_TEXT,
    APP_LINK: APP_LINK,
    APK_LINK: APK_LINK
  };
  window.shareApp = shareApp;
  window.onNativeBarcode = onNativeBarcode;
})();