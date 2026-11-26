import { createRoot } from 'react-dom/client';
import '../index.css';

// Separate dev-only HTML entry; not a route in the authenticated application.
if (import.meta.env.DEV) {
  const { HandoverReviewHarness } = await import('../components/handover/HandoverReviewHarness');
  const root = document.getElementById('root');
  if (root) createRoot(root).render(<HandoverReviewHarness />);
}
