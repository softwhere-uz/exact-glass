// exact-glass's web view, without a browser, and the package's manifests: the view is made on a small fake DOM, as
// Exact's web host makes a package view (a constructor given its element and props, `setProps` on each update,
// `destroy`), and the suite checks the CSS it writes; then that the interface, the three implementations, the
// component and each half's prop reading agree. The Android and iOS drawing is checked on devices (test/checklist.md);
// the Android half's logic by test/kotlin.sh.
//
// usage: bun test/web.test.mjs
import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { roster, implementation, glassStyle } from '../web/index.js';

const here = resolve(import.meta.dir, '..');
let failures = 0;
const check = (name, ok, detail) => {
  if (!ok) failures++;
  console.log(`${ok ? 'PASS' : 'FAIL'} web ${name}${ok ? '' : `: ${detail}`}`);
};

function fakeDocument(backdrop = true) {
  const make = (tag) => {
    const attrs = new Map();
    const el = {
      tagName: tag.toUpperCase(), children: [], style: {}, ownerDocument: doc, parent: null, className: '',
      append(...kids) { for (const k of kids) { k.parent = el; el.children.push(k); } },
      remove() { if (el.parent) el.parent.children = el.parent.children.filter((c) => c !== el); el.parent = null; },
      setAttribute(k, v) { attrs.set(k, String(v)); },
      getAttribute(k) { return attrs.get(k) ?? null; },
    };
    return el;
  };
  const doc = { createElement: make, defaultView: { CSS: { supports: (p) => backdrop && /backdrop-filter/.test(p) } } };
  return doc;
}

const View = roster['glass-view']?.view;
check('the roster serves glass-view', typeof View === 'function', Object.keys(roster));
check('the implementation answers no names', JSON.stringify(implementation()) === '{}', JSON.stringify(implementation()));

const doc = fakeDocument(), element = doc.createElement('div');
const view = new View({ implementation: implementation(), element, props: {}, events: {}, view: '1' });
const box = element.children[0];
check('the box is placed in the element and hidden from readers', box?.className === 'exact-glass' && box.getAttribute('aria-hidden') === 'true', element.children.length);
check('the element keeps the place the page gives it', element.style.position === undefined, element.style.position);
check('it fills the element and takes no pointer', box.style.position === 'absolute' && box.style.inset === '0' && box.style.pointerEvents === 'none', JSON.stringify(box.style));
check('defaults: blur 24, saturate 1.8, white at 55 %', box.style.backdropFilter === 'blur(24px) saturate(1.8)' && box.style.webkitBackdropFilter === box.style.backdropFilter && box.style.background === 'rgba(255,255,255,0.55)', JSON.stringify(box.style));
check('no rim, square corners', box.style.border === 'none' && box.style.borderRadius === '0px 0px 0px 0px', box.style.border + ' ' + box.style.borderRadius);

view.setProps({ blurRadius: '30', saturation: 1.2, tint: 'rgba(28,28,30,0.6)', dim: '0.32', cornerRadius: 28, corners: 'top', rim: '#ffffff33', rimWidth: '2' });
check('numbers may be strings', box.style.backdropFilter === 'blur(30px) saturate(1.2)', box.style.backdropFilter);
check('top corners for a sheet', box.style.borderRadius === '28px 28px 0px 0px', box.style.borderRadius);
check('the rim', box.style.border === '2px solid #ffffff33', box.style.border);
check('the dim lies under the tint', box.style.background === 'linear-gradient(rgba(28,28,30,0.6), rgba(28,28,30,0.6)), rgba(0,0,0,0.32)', box.style.background);

view.setProps({ blurRadius: 'nope', corners: 'bottom', cornerRadius: 12, dim: 5 });
check('a value that does not parse is the default; ranges clamp', box.style.backdropFilter === 'blur(24px) saturate(1.8)' && box.style.background.endsWith('rgba(0,0,0,1)'), `${box.style.backdropFilter} ${box.style.background}`);
check('bottom corners', box.style.borderRadius === '0px 0px 12px 12px', box.style.borderRadius);

const old = fakeDocument(false), oldElement = old.createElement('div');
new View({ element: oldElement, props: { tint: 'rgba(255,255,255,0.5)', fallback: '#F4F4F6' } });
const oldBox = oldElement.children[0];
check('without backdrop-filter the solid fallback is drawn', oldBox.style.background === '#F4F4F6' && oldBox.style.backdropFilter === 'none', JSON.stringify(oldBox.style));
check('the fallback defaults to the tint', glassStyle({ tint: 'red' }, false).background === 'red', glassStyle({ tint: 'red' }, false).background);

view.destroy();
check('destroy removes the box', element.children.length === 0, element.children.length);

// The manifests and the halves agree.
const json = (p) => JSON.parse(readFileSync(resolve(here, p), 'utf8'));
const pkg = json('package.json'), iface = json('exact.json');
const props = Object.keys(iface.views['glass-view'].props).sort();
check('package and interface share name and version', pkg.name === iface.name && pkg.version === iface.version, `${pkg.version} ${iface.version}`);
for (const half of ['android', 'apple', 'web']) {
  const m = json(`${half}/exact.json`);
  const major = iface.version.split('.').slice(0, 2).join('.');
  check(`${half} implements this interface`, m.kind === 'implementation' && m.implements === `${iface.name}@^${major}` && m.views.includes('glass-view'), m.implements);
  check(`${half}'s manifest is exported and packed`, pkg.exports[`./${half}`] === `./${half}/exact.json` && pkg.files.includes(`${half}/exact.json`), pkg.exports[`./${half}`]);
}
const kotlin = readFileSync(resolve(here, 'android/Props.kt'), 'utf8');
const swift = readFileSync(resolve(here, 'apple/GlassModule.swift'), 'utf8');
const web = readFileSync(resolve(here, 'web/index.js'), 'utf8');
const swiftReads = ['blurRadius', 'tint', 'dim', 'cornerRadius', 'corners', 'rim', 'rimWidth', 'material'];
check('Android reads every prop', props.every((p) => kotlin.includes(`"${p}"`)), props.filter((p) => !kotlin.includes(`"${p}"`)));
check('iOS reads every prop it can draw', swiftReads.every((p) => swift.includes(`"${p}"`)), swiftReads.filter((p) => !swift.includes(`"${p}"`)));
// card, cardFoot, tintOpen: Android's floating sheet card (the web's sheet is a box of its own).
check('the web reads every prop it can draw', props.filter((p) => !['material', 'snapshotKey', 'refraction', 'magnify', 'clear', 'live', 'outside', 'surface', 'card', 'cardFoot', 'tintOpen'].includes(p)).every((p) => web.includes(`props.${p}`)), props.filter((p) => !web.includes(`props.${p}`)));
const contract = readFileSync(resolve(here, 'glass.contract'), 'utf8');
const attrs = [...contract.matchAll(/\n\s+glass-view ([\s\S]*?)testId=testId/g)].map((m) => [...m[1].matchAll(/([\w-]+)=/g)].map((a) => a[1]))[0] ?? [];
const viewAttrs = attrs.filter((a) => !['position', 'inset', 'z-index', 'aria-hidden'].includes(a));
check('the component passes only declared props', viewAttrs.length > 0 && viewAttrs.every((a) => props.includes(a)), viewAttrs.filter((a) => !props.includes(a)));
check('the components guard the tag by platform', /if packaged\n\s+glass-view/.test(contract) && /derive packaged = page\.platform == "ios" or page\.platform == "web"/.test(contract) && /if page\.platform == "android"\n\s+glass-view/.test(contract), 'no guard');

if (failures > 0) { console.log(`${failures} web check(s) failed`); process.exit(1); }
console.log('all web checks pass');
