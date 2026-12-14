export function authDestination(state, role) {
  if (role !== 'ADMIN') return '/'
  const from = state?.from
  return typeof from === 'string' && from.startsWith('/') && !from.startsWith('//') && from.startsWith('/admin') ? from : '/admin'
}
export function authReturnState(state) { return { ...state?.returnState, ...(state?.cartIntent ? { cartIntent: state.cartIntent } : {}) } }
