// BrowserScan DOM -> JSON. Парсит по ТЕКСТУ заголовков (h2/h3), а не по CSS-классам:
// классы на сайте хешированные (_1pu5vjm и т.п.) и могут меняться при каждом деплое.
function bsExtract(doc) {
  const SKIP = new Set(['SCRIPT','STYLE','SVG','NOSCRIPT','INS','IFRAME','TEMPLATE']);
  const tokens = []; // {t, k: 'h2'|'h3'|'x'}
  (function walk(n) {
    for (const c of n.childNodes) {
      if (c.nodeType === 3) {
        const t = c.nodeValue.replace(/\s+/g, ' ').trim();
        if (!t) continue;
        const p = c.parentElement;
        const k = p && p.closest('h2') ? 'h2' : p && p.closest('h3') ? 'h3' : 'x';
        tokens.push({ t, k });
      } else if (c.nodeType === 1 && !SKIP.has(c.tagName.toUpperCase())) walk(c);
    }
  })(doc.body);

  const out = { summary: {}, sections: {} };
  const ipRe = /^(\d{1,3}(\.\d{1,3}){3}|[0-9a-f:]{6,})$/i;

  // верхний блок: IP + "город / страна" идут до первого h3
  const firstH3 = tokens.findIndex(x => x.k === 'h3');
  const head = tokens.slice(0, firstH3);
  const ipIdx = head.findIndex(x => ipRe.test(x.t));
  if (ipIdx >= 0) { out.summary.ip = head[ipIdx].t; out.summary.place = (head[ipIdx + 1] || {}).t || ''; }

  // The top block shows a placeholder ("---.---.---.---") until the page's own IP lookup answers,
  // and the layout around it has moved before. So when the head has no address, look for one the
  // way a person would: an address-shaped token near the top, then the "IP address" section's own
  // "IP" field. A page whose lookup never answered still has none, and that is reported, not hidden.
  if (!out.summary.ip) {
    const v4 = /^\d{1,3}(\.\d{1,3}){3}$/;
    const near = tokens.slice(0, 80).find(x => v4.test(x.t));
    if (near) out.summary.ip = near.t;
  }

  const au = tokens.findIndex(x => /authenticity/i.test(x.t));
  if (au >= 0) out.summary.authenticity = (tokens[au + 1] || {}).t || '';

  // сегментация: h2 = секция, h3 = поле, всё до следующего заголовка = значение
  let section = 'summary', label = null, buf = [];
  const flush = () => {
    if (label === null) return;
    const bag = section === 'summary' ? out.summary : (out.sections[section] ||= {});
    let v = buf.filter(s => !/^(Detection|Sign In|Ad)$/i.test(s));
    bag[label] = v.join(' | ');
    buf = []; label = null;
  };
  for (let i = Math.max(firstH3, 0); i < tokens.length; i++) {
    const x = tokens[i];
    if (x.k === 'h2') { flush(); section = x.t; continue; }
    if (x.k === 'h3') { flush(); label = x.t.replace(/:$/, ''); continue; }
    if (/^DNS Leak Test$/.test(x.t) && section !== 'summary') break; // дальше только футер
    if (/authenticity/i.test(x.t)) { flush(); continue; }
    if (label !== null) buf.push(x.t);
  }
  flush();
  if (!out.summary.ip) {
    const field = (out.sections['IP address'] || {})['IP'] || '';
    const m = field.match(/(\d{1,3}(?:\.\d{1,3}){3})/);
    if (m) out.summary.ip = m[1];
  }
  // what the top of the page looked like, for the diagnostics when the address is still missing
  out.head = head.slice(0, 6).map(x => x.k + ':' + x.t.slice(0, 16));
  return out;
}
if (typeof module !== 'undefined') module.exports = bsExtract;
