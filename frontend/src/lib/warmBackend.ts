// The free host puts the backend to sleep after a quiet spell and takes minutes to wake it. The first page a visitor opens (home,
// a bank page, login) says nothing to the backend, so the wake-up would only start when they press Log in. This sends the cheapest
// possible request the moment any page opens, so the backend is already waking while they read. It reads nothing and sends no
// cookies; the answer is ignored.
let sent = false

export function warmBackend(): void {
  if (sent) return
  sent = true
  fetch('/api/v1/health', { cache: 'no-store', credentials: 'omit' }).catch(() => {
    // a sleeping or unreachable backend is the normal case here
  })
}
