import { createAuthSession } from '../utils/auth-session.js'
import { getCurrentUser } from '../api/index.js'

export const auth = createAuthSession({
  storage: localStorage,
  fetchUser: () => getCurrentUser(),
})
