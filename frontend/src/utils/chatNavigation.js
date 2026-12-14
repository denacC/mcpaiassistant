
export function chatReturnRoute(value) {
  if (typeof value !== 'string' || !/^\/(?!\/)/.test(value) || /[\\\s]/.test(value)) return '/';
  const path = value.split(/[?#]/)[0];
  return /^(?:\/|\/products(?:\/\d+)?|\/cart|\/checkout|\/account(?:\/orders(?:\/\d+)?)?)$/.test(path) ? value : '/';
}

export function isChatAuthRoute(pathname) {
  return ['/login', '/register', '/forgot-password'].includes(pathname.replace(/\/+$/, '').toLowerCase());
}
