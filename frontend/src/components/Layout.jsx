import { categoryNavigation, allProductsNavigation } from '../utils/navigation.js';
import { t } from "../i18n/bs.js";
import { useEffect, useRef, useState } from 'react';
import { Link, NavLink, Navigate, Outlet, useLocation, useNavigate } from 'react-router-dom';
import { Search, ShoppingBag, UserRound, ArrowUpRight, Menu, X, Truck, ShieldCheck, Headphones, Check, LoaderCircle } from 'lucide-react';
import OllamaIcon from './OllamaIcon.jsx';
import { useApp } from '../app/context';
import '../storefront.css';
import { Assistant } from '../features/assistant.jsx';
import { useCategories } from '../features/products.jsx';
function Logo() {
  return <Link to="/" className="logo" aria-label="AIShop — početna stranica"><img className="brand-image" src="/aishop-logo.svg" alt="AIShop" width="168" height="45" fetchPriority="high" /></Link>;
}
function Newsletter() {
  const [status, setStatus] = useState('idle');
  const [email, setEmail] = useState('');
  const timers = useRef([]);
  useEffect(() => () => timers.current.forEach(clearTimeout), []);
  const submit = event => {
    event.preventDefault();
    if (status !== 'idle') return;
    setStatus('sending');
    timers.current.push(setTimeout(() => setStatus('done'), 800));
    timers.current.push(setTimeout(() => { setStatus('idle'); setEmail(''); }, 4500));
  };
  return <form className="newsletter" onSubmit={submit}><strong>Prijavi se na newsletter</strong><div className="newsletter-row"><input type="email" required aria-label="Unesite email adresu" placeholder="Unesite email adresu" autoComplete="off" value={email} readOnly={status !== 'idle'} onChange={event => setEmail(event.target.value)} /><button type="submit" className={`btn newsletter-btn ${status}`} disabled={status === 'sending'}>{status === 'sending' ? <LoaderCircle size={18} className="spin" aria-hidden="true" /> : status === 'done' ? <><Check size={18} aria-hidden="true" />Prijavljeni</> : 'Prijava'}</button></div></form>;
}
export function StoreLayout() {
  const { user } = useApp();
  if (user?.role === 'ADMIN') return <Navigate to="/admin" replace />;
  return <StoreShell />;
}
function StoreShell() {
  const {
    user,
    cart
  } = useApp();
  const [open, setOpen] = useState(false);
  const toggle = useRef(null);
  useEffect(() => {
    if (!open) return;
    const onKey = event => { if (event.key === 'Escape') { setOpen(false); toggle.current?.focus(); } };
    document.addEventListener('keydown', onKey);
    return () => document.removeEventListener('keydown', onKey);
  }, [open]);
  const categories = useCategories();
  const { pathname, search } = useLocation();
  const navigate = useNavigate();
  const [query, setQuery] = useState('');
  const submitSearch = event => {
    event.preventDefault();
    const value = query.trim();
    navigate(value ? `/products?q=${encodeURIComponent(value)}` : '/products');
  };
  const authPage = ['/login', '/register', '/forgot-password'].includes(pathname);
  return <div className="storefront-theme aishop-ui"><a className="store-skip" href="#store-main">Preskoči na sadržaj</a><header className="store-header"><div className="container nav-main"><Logo /><form className="store-search" role="search" onSubmit={submitSearch}><input type="search" name="q" value={query} maxLength={100} aria-label={t("Search products")} onChange={event => setQuery(event.target.value)} /><button type="submit" className="icon-btn" aria-label={t("Search products")}><Search size={20} /></button></form><div className="nav-actions"><Link to={user?.role === 'ADMIN' ? '/admin' : user ? '/account' : '/login'} className="account-link" aria-label={user?.role === 'ADMIN' ? 'Administratorski panel' : user ? 'Moj korisnički račun' : 'Prijava'}><UserRound size={21} /><span>{user ? user.firstName : t("Sign in")}</span></Link><Link className="bag-link" to="/cart" aria-label={`Korpa: ${cart.totalItems} proizvoda`}><ShoppingBag size={22} /><b>{cart.totalItems}</b></Link><button ref={toggle} className="mobile-toggle icon-btn" aria-label={t("Toggle navigation")} aria-expanded={open} aria-controls="store-navigation" onClick={() => setOpen(!open)}>{open ? <X /> : <Menu />}</button></div></div><nav id="store-navigation" className={`container nav-links ${open ? 'open' : ''}`} onClick={() => setOpen(false)}><NavLink to="/" end>{t("Home")}</NavLink><Link to="/products" className={allProductsNavigation(pathname, search) ? 'active' : ''} aria-current={allProductsNavigation(pathname, search) ? 'page' : undefined}>{t("Shop all")}</Link>{categories.data?.map(category => <Link key={category.id} to={`/products?category=${category.id}`} className={categoryNavigation(pathname, search, category.id) ? 'active' : ''} aria-current={categoryNavigation(pathname, search, category.id) ? 'page' : undefined}>{category.name}</Link>)}<NavLink className="ai-link" to="/assistant"><OllamaIcon size={16} />{t("AI Assistant")}</NavLink></nav></header><main id="store-main" tabIndex={-1}><Assistant /><Outlet /></main>{!authPage && <footer><div className="container footer-grid"><div className="footer-brand"><Logo /><p className="footer-tagline">Ostvarite bolje iskustvo kupovine uz AIShop asistenta.</p><Newsletter /></div><div><strong>{t("Prodavnica")}</strong><Link to="/products">{t("Svi proizvodi")}</Link><Link to="/assistant">{t("AI asistent")}</Link><Link to="/cart">{t("Korpa")}</Link></div><div><strong>{t("Korisni\u010Dki ra\u010Dun")}</strong><Link to="/account">{t("Moj profil")}</Link><Link to="/account/orders">{t("Moje narud\u017Ebe")}</Link></div></div><div className="container footer-bottom"><span>© {new Date().getFullYear()} AIShop</span></div></footer>}</div>;
}
export { default as AdminLayout } from './AdminLayout.jsx';
