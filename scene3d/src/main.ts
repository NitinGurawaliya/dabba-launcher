import './style.css';
import { createApp } from './scene/createApp';

const container = document.getElementById('app');
if (!container) throw new Error('#app container missing');

const app = createApp(container);

// Vite HMR: tear the old scene down fully (GPU buffers, listeners, DOM) before re-running.
if (import.meta.hot) import.meta.hot.dispose(() => app.dispose());
