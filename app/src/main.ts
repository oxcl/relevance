import { mount } from 'svelte';
import '@fontsource-variable/figtree';
import '@fontsource-variable/roboto-mono';
import './styles/global.css';
import App from './App.svelte';
import { RETIRED_URLS, SITE_URL } from '$shared/store';

if (RETIRED_URLS.includes(location.origin)) location.replace(SITE_URL + location.pathname + location.search + location.hash);
else mount(App, { target: document.getElementById('app')! });
