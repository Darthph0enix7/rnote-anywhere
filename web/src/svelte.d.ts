// Module declaration for Svelte component imports; types come from svelte-check.
declare module '*.svelte' {
  import type { Component } from 'svelte';
  const component: Component;
  export default component;
}
