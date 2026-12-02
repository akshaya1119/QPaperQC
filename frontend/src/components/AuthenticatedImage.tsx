import { useEffect, useState } from 'react';
import apiClient from '../api/client';

interface Props {
  src: string;
  alt: string;
  className?: string;
}

// The logo endpoint requires a JWT, and a plain <img src> can't attach an Authorization
// header — so we fetch it as a blob ourselves and hand the browser an object URL instead.
export default function AuthenticatedImage({ src, alt, className }: Props) {
  const [objectUrl, setObjectUrl] = useState<string | null>(null);

  useEffect(() => {
    let currentUrl: string | null = null;
    let cancelled = false;

    apiClient
      .get(src, { responseType: 'blob' })
      .then((response) => {
        if (cancelled) return;
        currentUrl = URL.createObjectURL(response.data);
        setObjectUrl(currentUrl);
      })
      .catch(() => {
        // No logo, or it failed to load — just render nothing.
      });

    return () => {
      cancelled = true;
      if (currentUrl) {
        URL.revokeObjectURL(currentUrl);
      }
    };
  }, [src]);

  if (!objectUrl) {
    return null;
  }

  return <img src={objectUrl} alt={alt} className={className} />;
}
