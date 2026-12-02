import type { ReactNode } from 'react';
import { Navigate } from 'react-router-dom';
import { usePlatformAuth } from '../auth/PlatformAuthContext';

export default function PlatformProtectedRoute({ children }: { children: ReactNode }) {
  const { admin } = usePlatformAuth();

  if (!admin) {
    return <Navigate to="/platform-login" replace />;
  }

  return <>{children}</>;
}
