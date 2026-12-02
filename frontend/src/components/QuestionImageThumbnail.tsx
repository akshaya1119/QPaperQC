import { useEffect, useState } from 'react';
import apiClient from '../api/client';
import { extractedQuestionImageUrl } from '../api/manuscriptProcessing';
import './QuestionImageThumbnail.css';

interface Props {
  transactionId: string;
  questionId: string;
}

/**
 * Fetches a question's cropped diagram/image as an authenticated blob (same pattern as
 * ManuscriptDocumentViewer — a plain <img src> can't carry the JWT) and renders it as a small
 * thumbnail. Renders nothing if the fetch fails — a missing crop just means no image was
 * captured for this question, not something to surface as an error to the reviewer.
 */
export default function QuestionImageThumbnail({ transactionId, questionId }: Props) {
  const [imageUrl, setImageUrl] = useState<string | null>(null);

  useEffect(() => {
    let cancelled = false;
    let objectUrl: string | null = null;

    apiClient
      .get(extractedQuestionImageUrl(transactionId, questionId), { responseType: 'blob' })
      .then((response) => {
        if (cancelled) return;
        objectUrl = URL.createObjectURL(response.data as Blob);
        setImageUrl(objectUrl);
      })
      .catch(() => {
        // No crop for this question — nothing to show.
      });

    return () => {
      cancelled = true;
      if (objectUrl) URL.revokeObjectURL(objectUrl);
    };
  }, [transactionId, questionId]);

  if (!imageUrl) {
    return null;
  }

  return (
    <span className="question-image-thumbnail">
      <img src={imageUrl} alt="Question diagram" />
    </span>
  );
}
