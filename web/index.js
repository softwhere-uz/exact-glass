// exact-glass on the web: a `glass-view` is a box with CSS `backdrop-filter`
// (blur and saturate), its tint as the background, a dim under the tint, the
// rounded corners and the rim. A browser blurs what is painted beneath the box
// live, a modal's page included, so nothing is copied as on Android. Where the
// browser has no backdrop-filter, the solid `fallback` colour is drawn instead.
//
// Props are strings or numbers; a value that does not parse is the default.

const num = (v, d, lo, hi) => {
  const n = typeof v === 'number' ? v : Number.parseFloat(v);
  return Number.isFinite(n) ? Math.min(Math.max(n, lo), hi) : d;
};
const text = (v) => (typeof v === 'string' && v.trim() !== '' ? v.trim() : null);

/** What a glass-view draws, as CSS declarations (exported for the tests). */
export function glassStyle(props, supportsBackdrop = true) {
  const blur = num(props.blurRadius, 24, 0, 200);
  const saturation = num(props.saturation, 1.8, 0, 4);
  const tint = text(props.tint) ?? 'rgba(255,255,255,0.55)';
  const fallback = text(props.fallback) ?? tint;
  const dim = num(props.dim, 0, 0, 1);
  const r = num(props.cornerRadius, 0, 0, 10000);
  const corners = (text(props.corners) ?? 'all').toLowerCase();
  const rim = text(props.rim);
  const rimWidth = num(props.rimWidth, 1, 0, 16);
  const highlight = num(props.highlight, 0, 0, 1);
  const top = corners === 'bottom' ? 0 : r, bottom = corners === 'top' ? 0 : r;
  const filter = `blur(${blur}px) saturate(${saturation})`;
  const style = {
    position: 'absolute',
    inset: '0',
    pointerEvents: 'none',
    boxSizing: 'border-box',
    borderRadius: `${top}px ${top}px ${bottom}px ${bottom}px`,
    border: rim ? `${rimWidth}px solid ${rim}` : 'none',
    // The light the edge catches (no lens: CSS cannot bend a backdrop).
    boxShadow: highlight > 0 ? `inset 1px 1.5px 1px rgba(255,255,255,${highlight}), inset -1px -1px 1px rgba(255,255,255,${highlight * 0.35})` : 'none',
  };
  if (supportsBackdrop) {
    style.backdropFilter = filter;
    style.webkitBackdropFilter = filter;
    style.background = dim > 0 ? `linear-gradient(${tint}, ${tint}), rgba(0,0,0,${dim})` : tint;
  } else {
    style.backdropFilter = 'none';
    style.webkitBackdropFilter = 'none';
    style.background = fallback;
  }
  return style;
}

const supports = (win) => {
  const css = win?.CSS;
  if (!css?.supports) return true;
  return css.supports('backdrop-filter', 'blur(1px)') || css.supports('-webkit-backdrop-filter', 'blur(1px)');
};

class GlassBox {
  constructor({ element, props }) {
    const doc = element.ownerDocument;
    // The element's own place is the page's (the components write `position="absolute" inset=0`): an inline
    // `position` here would win over Exact's and lay the view out in the flow, at no size.
    this.box = doc.createElement('div');
    this.box.className = 'exact-glass';
    this.box.setAttribute('aria-hidden', 'true');
    this.backdrop = supports(doc.defaultView);
    element.append(this.box);
    this.setProps(props);
  }

  setProps(props) {
    Object.assign(this.box.style, glassStyle(props ?? {}, this.backdrop));
  }

  destroy() { this.box.remove(); }
}

export const roster = { 'glass-view': { view: GlassBox } };

export function implementation() {
  return {};
}
