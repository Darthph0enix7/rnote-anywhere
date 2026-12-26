import { mount } from 'svelte';
import App from './ui/App.svelte';
import './app.css';
import './controls.css';

// On touch screens a long press on the toolbar would open the browser context
// menu. Removing that menu stops the callout and the text selection it brings.
document.addEventListener('contextmenu', (e) => {
  if (e.target instanceof Element && e.target.closest('.chrome')) e.preventDefault();
});

// One page app: a touch drag must not scroll or bounce the document itself.
// A panel, menu, dialog, tab bar or sidebar that has something to scroll
// scrolls by touch as usual; everything else stays still.
document.addEventListener(
  'touchmove',
  (e) => {
    const touch = e.target instanceof Element ? e.target : null;
    for (let node = touch; node; node = node.parentElement) {
      const style = getComputedStyle(node);
      const scrollsY = /auto|scroll/.test(style.overflowY) && node.scrollHeight > node.clientHeight + 1;
      const scrollsX = /auto|scroll/.test(style.overflowX) && node.scrollWidth > node.clientWidth + 1;
      if ((scrollsY || scrollsX) && style.touchAction !== 'none') return;
    }
    e.preventDefault();
  },
  { passive: false },
);

const target = document.getElementById('app');
if (!target) throw new Error('#app not found');

mount(App, { target });
