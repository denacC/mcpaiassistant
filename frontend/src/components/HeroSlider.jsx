import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { Link } from 'react-router-dom';
import { ChevronLeft, ChevronRight } from 'lucide-react';
import './hero-slider.css';

export const SLIDES = [
  {
    name: 'Apple MacBook Pro 14 M4 Pro',
    match: 'apple macbook pro 14 m4 pro',
    image: '/hero/apple-macbook-pro-14-m4-pro.webp',
    ratio: 1.657,
    bg: 'linear-gradient(115deg, #efeff6 0%, #dcdbeb 52%, #c8c2db 100%)',
    glow: 'rgba(251,251,254, 0.85)',
    ring: 'rgba(47,52,106, 0.32)',
    shadow: 'rgba(39,35,77, 0.42)',
    theme: 'light',
    size: 0.78,
    x: 0,
    y: 0,
    rotate: 0,
  },
  {
    name: 'Sony WH-CH720N',
    match: 'sony wh-ch720n',
    image: '/hero/sony-wh-ch720n.webp',
    ratio: 0.925,
    bg: 'linear-gradient(115deg, #eff4f6 0%, #dbe6eb 52%, #c2cfdb 100%)',
    glow: 'rgba(251,253,254, 0.85)',
    ring: 'rgba(47,94,106, 0.32)',
    shadow: 'rgba(35,62,77, 0.42)',
    theme: 'light',
    size: 0.74,
    x: 0,
    y: 0,
    rotate: 0,
  },
  {
    name: 'Apple iPhone 16 128 GB',
    match: 'apple iphone 16 128 gb',
    image: '/hero/apple-iphone-16-128-gb.webp',
    ratio: 0.819,
    bg: 'linear-gradient(115deg, #f4f7fd 0%, #edf0fc 52%, #cccdf5 100%)',
    glow: 'rgba(251,252,254, 0.85)',
    ring: 'rgba(31,49,122, 0.32)',
    shadow: 'rgba(17,19,95, 0.42)',
    theme: 'light',
    size: 0.78,
    x: 0,
    y: 0,
    rotate: 0,
  },
];

const AUTOPLAY_MS = 5500;
const SWIPE_PX = 40;

const words = value => (value ?? '').toLowerCase().split(/[^a-z0-9]+/).filter(Boolean);

function findProduct(products, match) {
  const wanted = words(match);
  return products.find(product => {
    const have = new Set(words(product.name));
    return wanted.every(word => have.has(word));
  });
}

function useReducedMotion() {
  const query = '(prefers-reduced-motion: reduce)';
  const [reduced, setReduced] = useState(() => typeof window !== 'undefined' && window.matchMedia?.(query).matches);
  useEffect(() => {
    const media = window.matchMedia?.(query);
    if (!media) return undefined;
    const update = () => setReduced(media.matches);
    media.addEventListener('change', update);
    return () => media.removeEventListener('change', update);
  }, []);
  return reduced;
}

export default function HeroSlider({ products = [], slides = SLIDES }) {
  const count = slides.length;
  const [index, setIndex] = useState(0);
  const [hovered, setHovered] = useState(false);
  const [focused, setFocused] = useState(false);
  const [onScreen, setOnScreen] = useState(true);
  const [tabVisible, setTabVisible] = useState(() => typeof document === 'undefined' || !document.hidden);
  const reducedMotion = useReducedMotion();
  const rootRef = useRef(null);
  const swipe = useRef(null);
  const suppressClick = useRef(false);

  const paused = hovered || focused || !onScreen || !tabVisible;
  const autoplay = !reducedMotion && count > 1;

  const go = useCallback(step => setIndex(current => (current + step + count) % count), [count]);

  useEffect(() => {
    const onVisibility = () => setTabVisible(!document.hidden);
    document.addEventListener('visibilitychange', onVisibility);
    return () => document.removeEventListener('visibilitychange', onVisibility);
  }, []);

  useEffect(() => {
    const node = rootRef.current;
    if (!node || typeof IntersectionObserver === 'undefined') return undefined;
    const observer = new IntersectionObserver(([entry]) => setOnScreen(entry.isIntersecting), { threshold: 0.25 });
    observer.observe(node);
    return () => observer.disconnect();
  }, []);

  const linked = useMemo(() => slides.map(slide => {
    const product = findProduct(products, slide.match);
    return { ...slide, to: product ? `/products/${product.id}` : '/products', label: product?.name ?? slide.name };
  }), [slides, products]);

  const onKeyDown = event => {
    if (event.key === 'ArrowLeft') { event.preventDefault(); go(-1); }
    if (event.key === 'ArrowRight') { event.preventDefault(); go(1); }
  };

  const onPointerDown = event => {
    if (event.pointerType === 'mouse' && event.button !== 0) return;
    swipe.current = { x: event.clientX, y: event.clientY };
  };
  const onPointerUp = event => {
    const start = swipe.current;
    swipe.current = null;
    if (!start) return;
    const dx = event.clientX - start.x;
    const dy = event.clientY - start.y;
    if (Math.abs(dx) > SWIPE_PX && Math.abs(dx) > Math.abs(dy) * 1.2) {
      suppressClick.current = true;
      go(dx < 0 ? 1 : -1);
    }
  };
  const onClickCapture = event => {
    if (suppressClick.current) {
      suppressClick.current = false;
      event.preventDefault();
      event.stopPropagation();
    }
  };

  const current = linked[index];

  return <section
    ref={rootRef}
    className="hs"
    data-theme={current.theme}
    data-paused={paused || !autoplay ? 'true' : 'false'}
    data-motion={reducedMotion ? 'reduced' : 'full'}
    aria-roledescription="karusel"
    aria-label="Izdvojeni proizvodi"
    onKeyDown={onKeyDown}
    onPointerEnter={event => { if (event.pointerType === 'mouse') setHovered(true); }}
    onPointerLeave={() => { setHovered(false); swipe.current = null; }}
    onFocus={() => setFocused(true)}
    onBlur={event => { if (!event.currentTarget.contains(event.relatedTarget)) setFocused(false); }}
    onPointerDown={onPointerDown}
    onPointerUp={onPointerUp}
    onPointerCancel={() => { swipe.current = null; }}
    onClickCapture={onClickCapture}
  >
    <h1 className="hs-sr-only">AI Shop: izdvojeni proizvodi</h1>
    <div className="hs-track" aria-live={autoplay && !paused ? 'off' : 'polite'}>
      {linked.map((slide, i) => {
        const active = i === index;
        return <div
          key={slide.image}
          className={`hs-slide${active ? ' is-active' : ''}`}
          role="group"
          aria-roledescription="slajd"
          aria-label={`${i + 1} od ${count}: ${slide.label}`}
          aria-hidden={!active}
          inert={!active}
          style={{
            '--hs-bg': slide.bg,
            '--hs-glow': slide.glow,
            '--hs-ring': slide.ring,
            '--hs-shadow': slide.shadow,
            '--hs-ratio': slide.ratio,
            '--hs-size': slide.size,
            '--hs-x': slide.x,
            '--hs-y': slide.y,
            '--hs-rot': `${slide.rotate}deg`,
          }}
        >
          <Link className="hs-link" to={slide.to} aria-label={`Pogledaj proizvod: ${slide.label}`} draggable={false}>
            <span className="hs-stage" aria-hidden="true">
              <span className="hs-glow" />
              <span className="hs-ring hs-ring-1" />
              <span className="hs-ring hs-ring-2" />
              <span className="hs-ring hs-ring-3" />
              <span className="hs-floor" />
              <span className="hs-product">
                <span className="hs-fly">
                  <img
                    className="hs-img"
                    src={slide.image}
                    alt=""
                    draggable={false}
                    decoding="async"
                    loading={i === 0 ? 'eager' : 'lazy'}
                    fetchPriority={i === 0 ? 'high' : 'low'}
                  />
                </span>
              </span>
            </span>
          </Link>
        </div>;
      })}
    </div>

    {count > 1 && <div className="hs-controls">
      <div className="hs-progress">
        {linked.map((slide, i) => <button
          key={slide.image}
          type="button"
          className={`hs-bar${i === index ? ' is-active' : ''}${i < index ? ' is-done' : ''}`}
          aria-label={`Prikaži slajd ${i + 1}: ${slide.label}`}
          aria-current={i === index ? 'true' : undefined}
          onClick={() => setIndex(i)}
        >
          <span className="hs-bar-track">
            <span
              key={i === index ? `run-${index}` : 'idle'}
              className="hs-bar-fill"
              style={i === index && autoplay ? { animationDuration: `${AUTOPLAY_MS}ms` } : undefined}
              onAnimationEnd={i === index && autoplay ? () => go(1) : undefined}
            />
          </span>
        </button>)}
      </div>
      <div className="hs-arrows">
        <button type="button" className="hs-arrow" aria-label="Prethodni slajd" onClick={() => go(-1)}><ChevronLeft aria-hidden="true" /></button>
        <button type="button" className="hs-arrow" aria-label="Sljedeći slajd" onClick={() => go(1)}><ChevronRight aria-hidden="true" /></button>
      </div>
    </div>}
  </section>;
}
