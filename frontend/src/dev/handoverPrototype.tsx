import { createRoot } from 'react-dom/client';
import '../index.css';

// Separate dev-only HTML entry; not a route in the authenticated application.
if (import.meta.env.DEV) {
  const { HandoverPrototype } = await import('../components/handover/HandoverPrototype');
  const root = document.getElementById('root');
  if (root) createRoot(root).render(<HandoverPrototype />);
}
