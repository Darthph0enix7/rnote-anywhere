import { mount } from 'svelte';
import App from './ui/App.svelte';
import './app.css';

// On touch screens a long press on the toolbar would open the browser context
// menu. Removing that menu stops the callout and the text selection it brings.
document.addEventListener('contextmenu', (e) => {
  if (e.target instanceof Element && e.target.closest('.chrome')) e.preventDefault();
});

// One page app: a touch drag must not scroll or bounce the document itself.
document.addEventListener('touchmove', (e) => e.preventDefault(), { passive: false });

const target = document.getElementById('app');
if (!target) throw new Error('#app not found');

mount(App, { target });
