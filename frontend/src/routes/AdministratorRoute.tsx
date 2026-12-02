import type { ReactNode } from 'react';
import { Navigate } from 'react-router-dom';
import { useAuth } from '../auth/AuthContext';

export default function AdministratorRoute({ children }: { children: ReactNode }) {
  const { user } = useAuth();

  if (user?.role !== 'ADMINISTRATOR') {
    return <Navigate to="/" replace />;
  }

  return <>{children}</>;
}
