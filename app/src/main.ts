import { mount } from 'svelte';
import '@fontsource-variable/figtree';
import '@fontsource-variable/roboto-mono';
import './styles/global.css';
import App from './App.svelte';

mount(App, { target: document.getElementById('app')! });
