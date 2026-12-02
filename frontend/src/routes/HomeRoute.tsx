import type { ReactNode } from 'react';
import { useAuth } from '../auth/AuthContext';
import HomePage from '../pages/HomePage';

/** "/" is the Dashboard when signed in, and the public homepage otherwise. */
export default function HomeRoute({ children }: { children: ReactNode }) {
  const { user } = useAuth();
  return user ? <>{children}</> : <HomePage />;
}
