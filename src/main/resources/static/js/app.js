document.addEventListener('DOMContentLoaded', () => {
    let csrfToken = '';
    let currentPath = '';
    let ws = null;
    let wsReconnectTimer = null;
    let confirmCallback = null;
    const cmdHistory = [];
    let cmdHistoryIdx = -1;

    const translations = {
        en: {
            'login-subtitle': 'Universal Minecraft Server Control Panel',
            'login-user': 'Username',
            'login-pass': 'Password',
            'login-btn': 'Sign In',
            'nav-console': 'Console',
            'nav-players': 'Players',
            'nav-files': 'Files',
            'nav-worlds': 'Worlds',
            'nav-plugins': 'Mods & Plugins',
            'nav-backups': 'Backups',
            'nav-performance': 'Performance',
            'nav-settings': 'Settings',
            'status-online': 'RCON Connected',
            'status-offline': 'RCON Offline',
            'btn-logout': 'Logout',
            'console-title': 'Live Server Console',
            'btn-clear': 'Clear',
            'btn-send': 'Send',
            'players-title': 'Online Players',
            'worlds-title': 'Server Worlds & Dimensions',
            'btn-save-worlds': 'Save All Worlds',
            'stat-players': 'Players',
            'stat-time': 'Time',
            'stat-weather': 'Weather',
            'stat-difficulty': 'Difficulty',
            'stat-size': 'Size',
            'btn-weather': 'WEATHER',
            'btn-time': 'TIME',
            'btn-difficulty': 'DIFFICULTY',
            'files-title': 'Server File Manager',
            'btn-upload': 'Upload File',
            'btn-refresh': 'Refresh',
            'plugins-title': 'Installed Mods & Plugins',
            'table-username': 'Username',
            'table-player-id': 'UUID',
            'table-current-world': 'Dimension',
            'table-ip': 'IP Address',
            'table-health': 'Health',
            'table-hunger': 'Hunger',
            'table-gamemode': 'Gamemode',
            'table-playtime': 'Playtime',
            'table-filename': 'Archive Name',
            'table-size': 'Size',
            'table-date': 'Created',
            'table-actions': 'Actions',
            'chart-cpu': 'CPU Load (%)',
            'chart-ram': 'Memory Usage (GB)',
            'backups-title': 'World Backups',
            'btn-create-backup': 'Create Backup Now',
            'settings-title': 'Dashboard & Security Settings',
            'settings-desc': 'Compatible with Vanilla, Paper, Spigot, Purpur, Fabric, Forge, and NeoForge across any Minecraft version.',
            'pwd-card-title': 'Change Admin Password',
            'pwd-card-desc': 'Update your dashboard password. Stored securely as a salted PBKDF2-SHA256 hash in config.properties.',
            'pwd-current': 'Current Password',
            'pwd-new': 'New Password (min. 8 characters)',
            'pwd-save': 'Update Password',
            'env-card-title': 'Detected Server Environment',
            'btn-stop': 'Stop Minecraft Server',
            'overview-title': 'System & Server Performance',
            'stat-cpu-cores': 'CPU Cores',
            'stat-disk': 'Storage',
            'control-title': 'Quick Server Controls',
            'btn-shutdown': 'Graceful Server Stop',
            'btn-reload': 'Reload Datapacks / Config',
            'sys-no-players': 'No players currently online'
        },
        es: {
            'login-subtitle': 'Panel Universal de Administración para Minecraft',
            'login-user': 'Usuario',
            'login-pass': 'Contraseña',
            'login-btn': 'Iniciar Sesión',
            'nav-console': 'Consola',
            'nav-players': 'Jugadores',
            'nav-files': 'Archivos',
            'nav-worlds': 'Mundos',
            'nav-plugins': 'Mods y Plugins',
            'nav-backups': 'Backups',
            'nav-performance': 'Rendimiento',
            'nav-settings': 'Ajustes',
            'status-online': 'RCON Conectado',
            'status-offline': 'RCON Desconectado',
            'btn-logout': 'Salir',
            'console-title': 'Consola en Vivo',
            'btn-clear': 'Limpiar',
            'btn-send': 'Enviar',
            'players-title': 'Jugadores Conectados',
            'worlds-title': 'Mundos y Dimensiones',
            'btn-save-worlds': 'Guardar Mundos',
            'stat-players': 'Jugadores',
            'stat-time': 'Hora',
            'stat-weather': 'Clima',
            'stat-difficulty': 'Dificultad',
            'stat-size': 'Tamaño',
            'btn-weather': 'CLIMA',
            'btn-time': 'TIEMPO',
            'btn-difficulty': 'DIFICULTAD',
            'files-title': 'Gestor de Archivos',
            'btn-upload': 'Subir Archivo',
            'btn-refresh': 'Actualizar',
            'plugins-title': 'Mods y Plugins Instalados',
            'table-username': 'Usuario',
            'table-player-id': 'UUID',
            'table-current-world': 'Dimensión',
            'table-ip': 'Dirección IP',
            'table-health': 'Vida',
            'table-hunger': 'Hambre',
            'table-gamemode': 'Modo',
            'table-playtime': 'Tiempo Activo',
            'table-filename': 'Archivo',
            'table-size': 'Tamaño',
            'table-date': 'Fecha',
            'table-actions': 'Acciones',
            'chart-cpu': 'Carga de CPU (%)',
            'chart-ram': 'Uso de Memoria (GB)',
            'backups-title': 'Copias de Seguridad',
            'btn-create-backup': 'Crear Backup Ahora',
            'settings-title': 'Ajustes y Seguridad',
            'settings-desc': 'Compatible con Vanilla, Paper, Spigot, Purpur, Fabric, Forge y NeoForge en cualquier versión de Minecraft.',
            'pwd-card-title': 'Cambiar Contraseña de Administrador',
            'pwd-card-desc': 'Actualiza tu clave de acceso. Se almacena cifrada con PBKDF2-SHA256 en config.properties.',
            'pwd-current': 'Contraseña Actual',
            'pwd-new': 'Nueva Contraseña (mín. 8 caracteres)',
            'pwd-save': 'Actualizar Contraseña',
            'env-card-title': 'Entorno Detectado',
            'btn-stop': 'Detener Servidor Minecraft',
            'overview-title': 'Rendimiento del Sistema y Servidor',
            'stat-cpu-cores': 'Núcleos CPU',
            'stat-disk': 'Almacenamiento',
            'control-title': 'Controles Rápidos',
            'btn-shutdown': 'Apagado Seguro',
            'btn-reload': 'Recargar Datapacks / Config',
            'sys-no-players': 'No hay jugadores conectados en este momento'
        },
        fr: {
            'nav-console': 'Console', 'nav-players': 'Joueurs', 'nav-files': 'Fichiers', 'nav-worlds': 'Mondes',
            'nav-plugins': 'Mods & Plugins', 'nav-backups': 'Sauvegardes', 'nav-performance': 'Performance', 'nav-settings': 'Paramètres',
            'status-online': 'RCON Connecté', 'status-offline': 'RCON Hors Ligne', 'btn-logout': 'Quitter',
            'console-title': 'Console en Direct', 'btn-clear': 'Effacer', 'btn-send': 'Envoyer',
            'players-title': 'Joueurs en Ligne', 'worlds-title': 'Mondes du Serveur', 'btn-save-worlds': 'Sauvegarder Mondes',
            'stat-players': 'Joueurs', 'stat-time': 'Temps', 'stat-weather': 'Météo', 'stat-difficulty': 'Difficulté', 'stat-size': 'Taille',
            'btn-weather': 'MÉTÉO', 'btn-time': 'TEMPS', 'btn-difficulty': 'DIFFICULTÉ',
            'files-title': 'Gestionnaire de Fichiers', 'btn-upload': 'Téléverser', 'btn-refresh': 'Actualiser',
            'plugins-title': 'Mods & Plugins Installés', 'backups-title': 'Sauvegardes', 'btn-create-backup': 'Créer une Sauvegarde',
            'overview-title': 'Performance Système', 'stat-cpu-cores': 'Cœurs CPU', 'stat-disk': 'Disque',
            'control-title': 'Contrôle Rapide', 'btn-shutdown': 'Arrêter le Serveur', 'btn-reload': 'Recharger',
            'sys-no-players': 'Aucun joueur en ligne'
        },
        de: {
            'nav-console': 'Konsole', 'nav-players': 'Spieler', 'nav-files': 'Dateien', 'nav-worlds': 'Welten',
            'nav-plugins': 'Mods & Plugins', 'nav-backups': 'Backups', 'nav-performance': 'Leistung', 'nav-settings': 'Einstellungen',
            'status-online': 'RCON Verbunden', 'status-offline': 'RCON Offline', 'btn-logout': 'Abmelden',
            'console-title': 'Live-Konsole', 'btn-clear': 'Leeren', 'btn-send': 'Senden',
            'players-title': 'Online-Spieler', 'worlds-title': 'Serverwelten', 'btn-save-worlds': 'Welten Speichern',
            'stat-players': 'Spieler', 'stat-time': 'Zeit', 'stat-weather': 'Wetter', 'stat-difficulty': 'Schwierigkeit', 'stat-size': 'Größe',
            'btn-weather': 'WETTER', 'btn-time': 'ZEIT', 'btn-difficulty': 'SCHWIERIGKEIT',
            'files-title': 'Dateimanager', 'btn-upload': 'Hochladen', 'btn-refresh': 'Aktualisieren',
            'plugins-title': 'Installierte Mods & Plugins', 'backups-title': 'Backups', 'btn-create-backup': 'Backup Erstellen',
            'overview-title': 'Systemleistung', 'stat-cpu-cores': 'CPU-Kerne', 'stat-disk': 'Speicher',
            'control-title': 'Schnellsteuerung', 'btn-shutdown': 'Server Stoppen', 'btn-reload': 'Neu Laden',
            'sys-no-players': 'Keine Spieler online'
        },
        pt: {
            'nav-console': 'Console', 'nav-players': 'Jogadores', 'nav-files': 'Arquivos', 'nav-worlds': 'Mundos',
            'nav-plugins': 'Mods e Plugins', 'nav-backups': 'Backups', 'nav-performance': 'Desempenho', 'nav-settings': 'Configurações',
            'status-online': 'RCON Conectado', 'status-offline': 'RCON Offline', 'btn-logout': 'Sair',
            'console-title': 'Console ao Vivo', 'btn-clear': 'Limpar', 'btn-send': 'Enviar',
            'players-title': 'Jogadores Online', 'worlds-title': 'Mundos do Servidor', 'btn-save-worlds': 'Salvar Mundos',
            'stat-players': 'Jogadores', 'stat-time': 'Tempo', 'stat-weather': 'Clima', 'stat-difficulty': 'Dificuldade', 'stat-size': 'Tamanho',
            'btn-weather': 'CLIMA', 'btn-time': 'TEMPO', 'btn-difficulty': 'DIFICULDADE',
            'files-title': 'Gerenciador de Arquivos', 'btn-upload': 'Enviar Arquivo', 'btn-refresh': 'Atualizar',
            'plugins-title': 'Mods e Plugins Instalados', 'backups-title': 'Backups', 'btn-create-backup': 'Criar Backup Agora',
            'overview-title': 'Desempenho do Sistema', 'stat-cpu-cores': 'Núcleos CPU', 'stat-disk': 'Armazenamento',
            'control-title': 'Controle Rápido', 'btn-shutdown': 'Parar Servidor', 'btn-reload': 'Recarregar',
            'sys-no-players': 'Nenhum jogador online'
        }
    };

    let currentLang = localStorage.getItem('mcdash_lang') || 'en';
    if (!translations[currentLang]) currentLang = 'en';

    function t(key) {
        return (translations[currentLang] && translations[currentLang][key]) || translations.en[key] || key;
    }

    // Safe SVG Icon Builder (renders crisp vector icons on every OS without emoji font dependencies)
    function svgIcon(pathData, color = 'currentColor', size = 18) {
        const ns = 'http://www.w3.org/2000/svg';
        const svg = document.createElementNS(ns, 'svg');
        svg.setAttribute('width', String(size));
        svg.setAttribute('height', String(size));
        svg.setAttribute('viewBox', '0 0 24 24');
        svg.setAttribute('fill', color);
        const path = document.createElementNS(ns, 'path');
        path.setAttribute('d', pathData);
        svg.appendChild(path);
        return svg;
    }

    const ICONS = {
        folder: () => svgIcon('M10 4H4a2 2 0 0 0-2 2v12a2 2 0 0 0 2 2h16a2 2 0 0 0 2-2V8a2 2 0 0 0-2-2h-8l-2-2z', '#fbbf24', 18),
        file: () => svgIcon('M14 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8l-6-6zm1 7V3.5L18.5 9H15z', '#818cf8', 18),
        hunger: () => svgIcon('M18.06 23h1.66c.84 0 1.53-.65 1.63-1.47L23 5.05h-5V1h-1.97v4.05h-4.97l.3 2.34c1.71.47 3.31 1.32 4.27 2.26 1.44 1.42 2.43 2.89 2.43 5.29V23zM1 22v-1h15.03v1c0 .54-.45 1-1.03 1H2c-.55 0-1-.46-1-1zm15.03-7C16.03 7 1 7 1 15h15.03zM1 17h15v2H1v-2z', '#f59e0b', 14),
        overworld: () => svgIcon('M12 2C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2zm-1 17.93c-3.95-.49-7-3.85-7-7.93 0-.62.08-1.21.21-1.79L9 15v1c0 1.1.9 2 2 2v1.93zm6.9-2.54c-.26-.81-1-1.39-1.9-1.39h-1v-3c0-.55-.45-1-1-1H8v-2h2c.55 0 1-.45 1-1V7h2c1.1 0 2-.9 2-2v-.41c2.93 1.19 5 4.06 5 7.41 0 2.08-.8 3.97-2.1 5.39z', '#4ade80', 24),
        nether: () => svgIcon('M13.5.67s.74 2.65.74 4.8c0 2.06-1.35 3.73-3.41 3.73-2.07 0-3.63-1.67-3.63-3.73l.03-.36C5.21 7.51 4 10.62 4 14c0 4.42 3.58 8 8 8s8-3.58 8-8C20 8.61 17.41 3.8 13.5.67zM11.71 19c-1.78 0-3.22-1.4-3.22-3.14 0-1.62 1.05-2.76 2.81-3.12 1.77-.36 3.6-1.21 4.62-2.58.39 1.29.59 2.65.59 4.04 0 2.65-2.15 4.8-4.8 4.8z', '#fb923c', 24),
        end: () => svgIcon('M12 2L9.19 8.63 2 9.24l5.46 4.73L5.82 21 12 17.27 18.18 21l-1.64-7.03L22 9.24l-7.19-.61L12 2z', '#c084fc', 24),
        custom: () => svgIcon('M12 2a10 10 0 1 0 10 10A10 10 0 0 0 12 2zm0 18a8 8 0 1 1 8-8 8 8 0 0 1-8 8zm-3.5-9L12 7.5 15.5 11 12 14.5 8.5 11z', '#38bdf8', 24)
    };

    // Safe DOM Element Builder (strictly avoids innerHTML)
    function el(tag, attrs = {}, ...children) {
        const node = document.createElement(tag);
        Object.entries(attrs).forEach(([k, v]) => {
            if (v === null || v === undefined) return;
            if (k === 'className') {
                node.className = v;
            } else if (k === 'textContent') {
                node.textContent = String(v);
            } else if (k.startsWith('on') && typeof v === 'function') {
                node.addEventListener(k.slice(2).toLowerCase(), v);
            } else {
                node.setAttribute(k, String(v));
            }
        });
        children.flat().forEach(child => {
            if (child === null || child === undefined) return;
            if (child instanceof Node) {
                node.appendChild(child);
            } else {
                node.appendChild(document.createTextNode(String(child)));
            }
        });
        return node;
    }

    function showToast(message, variant = 'info') {
        const container = document.getElementById('toast-container');
        const toast = el('div', { className: `toast ${variant}`, textContent: message });
        container.appendChild(toast);
        setTimeout(() => {
            toast.remove();
        }, 3800);
    }

    function askConfirm(title, message, onAccept) {
        document.getElementById('confirm-modal-title').textContent = title;
        document.getElementById('confirm-modal-message').textContent = message;
        confirmCallback = onAccept;
        document.getElementById('confirm-modal').classList.add('show-modal');
    }

    function closeConfirmModal() {
        document.getElementById('confirm-modal').classList.remove('show-modal');
        confirmCallback = null;
    }

    document.getElementById('close-confirm-modal').addEventListener('click', closeConfirmModal);
    document.getElementById('cancel-confirm-btn').addEventListener('click', closeConfirmModal);
    document.getElementById('accept-confirm-btn').addEventListener('click', () => {
        const fn = confirmCallback;
        closeConfirmModal();
        if (typeof fn === 'function') fn();
    });

    document.getElementById('close-preview-modal').addEventListener('click', () => {
        document.getElementById('preview-modal').classList.remove('show-modal');
    });

    async function apiFetch(url, options = {}) {
        const method = (options.method || 'GET').toUpperCase();
        const headers = Object.assign({}, options.headers || {}, {
            'X-Requested-With': 'MCDash'
        });
        if (method === 'POST' && csrfToken) {
            headers['X-CSRF-Token'] = csrfToken;
        }
        const res = await fetch(url, Object.assign({}, options, { method, headers, credentials: 'same-origin' }));
        if (res.status === 401 && !url.includes('/api/auth/')) {
            showLoginOverlay();
            throw new Error('Unauthorized');
        }
        return res;
    }

    async function apiPostJson(url, payload = {}) {
        const res = await apiFetch(url, {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify(payload)
        });
        const data = await res.json().catch(() => ({}));
        if (!res.ok || data.error) {
            throw new Error(data.error || `Request failed (${res.status})`);
        }
        return data;
    }

    // Language Switcher
    function updateLangButton() {
        const btn = document.getElementById('current-lang-btn');
        const flagMap = { en: 'us', es: 'es', fr: 'fr', de: 'de', pt: 'pt' };
        btn.replaceChildren(
            el('img', { src: `https://flagcdn.com/w40/${flagMap[currentLang] || 'us'}.png`, className: 'flag-img', alt: currentLang }),
            ` ${currentLang.toUpperCase()}`
        );
    }

    function applyTranslations() {
        document.querySelectorAll('[data-i18n]').forEach(node => {
            const key = node.getAttribute('data-i18n');
            if (key) node.textContent = t(key);
        });
        const input = document.getElementById('console-input');
        if (input) {
            input.placeholder = currentLang === 'es'
                ? 'Escribe un comando RCON (ej. list, say Hola, save-all)...'
                : 'Type a server command (e.g. list, say Hello, save-all)...';
        }
        updateLangButton();
    }

    document.getElementById('current-lang-btn').addEventListener('click', (e) => {
        e.stopPropagation();
        document.getElementById('lang-menu').classList.toggle('show');
    });

    document.querySelectorAll('.lang-option').forEach(opt => {
        opt.addEventListener('click', () => {
            currentLang = opt.getAttribute('data-lang') || 'en';
            localStorage.setItem('mcdash_lang', currentLang);
            document.getElementById('lang-menu').classList.remove('show');
            applyTranslations();
            refreshActiveSection();
        });
    });

    window.addEventListener('click', (e) => {
        if (!e.target.closest('.lang-selector')) {
            document.getElementById('lang-menu').classList.remove('show');
        }
    });

    applyTranslations();

    // Authentication Lifecycle
    const authOverlay = document.getElementById('auth-overlay');
    const loginForm = document.getElementById('login-form');
    const loginError = document.getElementById('login-error');

    function showLoginOverlay() {
        csrfToken = '';
        if (ws) {
            ws.onclose = null;
            ws.close();
            ws = null;
        }
        authOverlay.classList.remove('hidden');
    }

    function hideLoginOverlay() {
        authOverlay.classList.add('hidden');
        loginError.classList.add('hidden');
    }

    async function checkSessionAndBoot() {
        try {
            const res = await fetch('/admpanel/api/auth/session', { credentials: 'same-origin' });
            const data = await res.json();
            if (data.authenticated) {
                csrfToken = data.csrfToken || '';
                hideLoginOverlay();
                bootDashboard();
            } else {
                showLoginOverlay();
            }
        } catch (_e) {
            showLoginOverlay();
        }
    }

    loginForm.addEventListener('submit', async (e) => {
        e.preventDefault();
        loginError.classList.add('hidden');
        const username = document.getElementById('login-username').value.trim();
        const password = document.getElementById('login-password').value;

        try {
            const res = await fetch('/admpanel/api/auth/login', {
                method: 'POST',
                headers: {
                    'Content-Type': 'application/json',
                    'X-Requested-With': 'MCDash'
                },
                credentials: 'same-origin',
                body: JSON.stringify({ username, password })
            });
            const data = await res.json();
            if (!res.ok || !data.authenticated) {
                loginError.textContent = data.error || 'Authentication failed';
                loginError.classList.remove('hidden');
                return;
            }
            csrfToken = data.csrfToken || '';
            document.getElementById('login-password').value = '';
            hideLoginOverlay();
            bootDashboard();
        } catch (_err) {
            loginError.textContent = 'Could not reach McDash.app backend';
            loginError.classList.remove('hidden');
        }
    });

    document.getElementById('sidebar-logout-btn').addEventListener('click', async () => {
        try {
            await apiFetch('/admpanel/api/auth/logout', { method: 'POST' });
        } catch (_e) {}
        csrfToken = '';
        window.location.reload();
    });

    // Mobile Sidebar Toggle & Section Navigation
    const sidebar = document.getElementById('sidebar');
    document.getElementById('menu-toggle').addEventListener('click', () => {
        sidebar.classList.toggle('active');
    });

    const navLinks = document.querySelectorAll('.nav-links li');
    const sections = document.querySelectorAll('main > section');

    function refreshActiveSection() {
        const activeLink = document.querySelector('.nav-links li.active');
        if (!activeLink || !csrfToken) return;
        const sectionId = activeLink.getAttribute('data-section');
        if (sectionId === 'players') loadPlayers();
        if (sectionId === 'files') loadFiles(currentPath);
        if (sectionId === 'worlds') loadWorlds();
        if (sectionId === 'plugins') loadAddons();
        if (sectionId === 'backups') loadBackups();
        if (sectionId === 'metrics' || sectionId === 'settings') loadOverview();
    }

    navLinks.forEach(link => {
        link.addEventListener('click', () => {
            const sectionId = link.getAttribute('data-section');
            navLinks.forEach(l => l.classList.remove('active'));
            link.classList.add('active');
            if (window.innerWidth <= 768) {
                sidebar.classList.remove('active');
            }
            sections.forEach(s => {
                s.classList.toggle('active-section', s.id === `${sectionId}-section`);
            });
            refreshActiveSection();
        });
    });

    // Console & WebSocket Stream
    const terminal = document.getElementById('terminal-output');
    const consoleInput = document.getElementById('console-input');

    function appendConsoleLine(text, extraClass = '') {
        const div = el('div', { className: `line ${extraClass}`.trim(), textContent: text });
        terminal.appendChild(div);
        while (terminal.childNodes.length > 500) {
            terminal.removeChild(terminal.firstChild);
        }
        terminal.scrollTop = terminal.scrollHeight;
    }

    function connectConsoleWebSocket() {
        if (ws) {
            ws.onclose = null;
            ws.close();
        }
        if (wsReconnectTimer) {
            clearTimeout(wsReconnectTimer);
            wsReconnectTimer = null;
        }

        terminal.replaceChildren();
        appendConsoleLine('Welcome to McDash.app — Universal Standalone Minecraft Dashboard', 'sys');
        appendConsoleLine('Streaming live server logs & RCON channel...', 'sys');

        const wsProto = window.location.protocol === 'https:' ? 'wss:' : 'ws:';
        ws = new WebSocket(`${wsProto}//${window.location.host}/admpanel/api/ws/console`);

        ws.onmessage = (event) => {
            const raw = String(event.data || '');
            if (raw.startsWith('[RCON Response]')) {
                appendConsoleLine(raw.replace('[RCON Response]', '').trim(), 'rcon-res');
            } else if (raw.includes('ERROR') || raw.includes('Exception')) {
                appendConsoleLine(raw, 'error');
            } else if (raw.includes('WARN')) {
                appendConsoleLine(raw, 'warn');
            } else {
                appendConsoleLine(raw, 'info');
            }
        };

        ws.onclose = () => {
            if (!csrfToken) return;
            wsReconnectTimer = setTimeout(connectConsoleWebSocket, 4000);
        };
    }

    async function dispatchConsoleCommand() {
        const cmd = consoleInput.value.trim();
        if (!cmd) return;
        cmdHistory.unshift(cmd);
        if (cmdHistory.length > 50) cmdHistory.pop();
        cmdHistoryIdx = -1;

        appendConsoleLine(`> ${cmd}`, 'sys');
        consoleInput.value = '';

        if (ws && ws.readyState === WebSocket.OPEN) {
            ws.send(cmd);
        } else {
            try {
                const res = await apiPostJson('/admpanel/api/console', { command: cmd });
                appendConsoleLine(res.response || 'OK', 'rcon-res');
            } catch (err) {
                appendConsoleLine(err.message, 'error');
            }
        }
    }

    consoleInput.addEventListener('keydown', (e) => {
        if (e.key === 'Enter') {
            e.preventDefault();
            dispatchConsoleCommand();
        } else if (e.key === 'ArrowUp' && cmdHistory.length > 0) {
            e.preventDefault();
            cmdHistoryIdx = Math.min(cmdHistoryIdx + 1, cmdHistory.length - 1);
            consoleInput.value = cmdHistory[cmdHistoryIdx];
        } else if (e.key === 'ArrowDown') {
            e.preventDefault();
            cmdHistoryIdx = Math.max(cmdHistoryIdx - 1, -1);
            consoleInput.value = cmdHistoryIdx >= 0 ? cmdHistory[cmdHistoryIdx] : '';
        }
    });

    document.getElementById('send-console-btn').addEventListener('click', dispatchConsoleCommand);
    document.getElementById('clear-console-btn').addEventListener('click', () => {
        terminal.replaceChildren();
        appendConsoleLine('Console output cleared.', 'sys');
    });

    // Overview & Charts
    let cpuChart = null;
    let ramChart = null;
    const cpuSeries = [];
    const ramSeries = [];
    const timeLabels = [];

    function ensureCharts() {
        if (cpuChart || typeof Chart === 'undefined') return;
        const cpuCanvas = document.getElementById('cpuChart');
        const ramCanvas = document.getElementById('ramChart');
        if (!cpuCanvas || !ramCanvas) return;

        const baseOpts = {
            responsive: true,
            maintainAspectRatio: false,
            scales: {
                x: { display: false },
                y: { beginAtZero: true, grid: { color: 'rgba(255,255,255,0.05)' }, ticks: { color: '#94a3b8' } }
            },
            plugins: { legend: { display: false } },
            elements: { line: { tension: 0.35 }, point: { radius: 0 } }
        };

        cpuChart = new Chart(cpuCanvas.getContext('2d'), {
            type: 'line',
            data: { labels: timeLabels, datasets: [{ data: cpuSeries, borderColor: '#a855f7', backgroundColor: 'rgba(168,85,247,0.14)', fill: true, borderWidth: 2 }] },
            options: baseOpts
        });

        ramChart = new Chart(ramCanvas.getContext('2d'), {
            type: 'line',
            data: { labels: timeLabels, datasets: [{ data: ramSeries, borderColor: '#22c55e', backgroundColor: 'rgba(34,197,94,0.14)', fill: true, borderWidth: 2 }] },
            options: baseOpts
        });
    }

    async function loadOverview() {
        if (!csrfToken) return;
        try {
            const res = await apiFetch('/admpanel/api/overview');
            const data = await res.json();

            const loader = data.loader || 'Vanilla';
            const ver = data.mc_version || 'Universal';
            document.getElementById('platform-badge').textContent = `${loader} • ${ver}`;
            document.getElementById('info-loader').textContent = loader;
            document.getElementById('info-version').textContent = ver;
            document.getElementById('info-world').textContent = data.level_name || 'world';
            document.getElementById('info-rcon').textContent = data.rcon_online ? 'Connected' : 'Offline';

            const rconDot = document.getElementById('rcon-dot');
            const rconLabel = document.getElementById('rcon-status-label');
            rconDot.className = `dot ${data.rcon_online ? 'online' : 'offline'}`;
            rconLabel.textContent = data.rcon_online ? t('status-online') : t('status-offline');

            if (data.addons_label && currentLang === 'en') {
                document.getElementById('nav-addons-item').textContent = data.addons_label;
                document.getElementById('addons-section-title').textContent = `Installed ${data.addons_label}`;
            }

            document.getElementById('cpu-cores-val').textContent = String(data.cpu_cores || '-');
            document.getElementById('tps-val').textContent = Number(data.tps || 20).toFixed(1);
            const usedRamGb = (Number(data.ram_used || 0) / 1024).toFixed(2);
            const totalRamGb = (Number(data.ram_total || 1) / 1024).toFixed(2);
            document.getElementById('ram-overview-val').textContent = `${usedRamGb} / ${totalRamGb} GB`;
            document.getElementById('disk-val').textContent = `${data.disk_used || 0} / ${data.disk_total || 0} GB`;

            ensureCharts();
            if (cpuChart && ramChart) {
                cpuSeries.push(Number(data.cpu_load || 0));
                ramSeries.push(Number(usedRamGb));
                timeLabels.push(new Date().toLocaleTimeString());
                if (cpuSeries.length > 24) {
                    cpuSeries.shift();
                    ramSeries.shift();
                    timeLabels.shift();
                }
                cpuChart.update('none');
                ramChart.update('none');
            }
        } catch (_e) {}
    }

    // Players Management
    async function loadPlayers() {
        const tbody = document.getElementById('players-container');
        const countBadge = document.getElementById('player-count');
        try {
            const res = await apiFetch('/admpanel/api/players');
            const players = await res.json();
            countBadge.textContent = String(players.length || 0);

            if (!Array.isArray(players) || players.length === 0) {
                tbody.replaceChildren(
                    el('tr', {}, el('td', { colspan: '9', className: 'empty-cell', textContent: t('sys-no-players') }))
                );
                return;
            }

            const rows = players.map(p => {
                const checkbox = el('input', { type: 'checkbox', className: 'player-checkbox', 'data-name': p.name });
                const avatar = el('img', {
                    src: `https://mc-heads.net/avatar/${encodeURIComponent(p.name)}/32`,
                    className: 'player-mini-avatar',
                    alt: p.name
                });
                return el('tr', { 'data-join-time': p.joinTime },
                    el('td', { 'data-label': 'Select' }, checkbox),
                    el('td', { 'data-label': t('table-username') },
                        el('div', { className: 'player-cell' }, avatar, el('span', { textContent: p.name }))
                    ),
                    el('td', { 'data-label': t('table-player-id') }, el('span', { className: 'uuid-text', textContent: p.uuid })),
                    el('td', { 'data-label': t('table-current-world'), textContent: p.world || 'Overworld' }),
                    el('td', { 'data-label': t('table-ip'), textContent: p.ip || 'Hidden' }),
                    el('td', { 'data-label': t('table-health') },
                        el('div', { className: 'stat-badge' }, el('span', { className: 'heart-icon', textContent: '❤' }), ` ${p.health ?? 20}`)
                    ),
                    el('td', { 'data-label': t('table-hunger') },
                        el('div', { className: 'stat-badge' }, ICONS.hunger(), ` ${p.hunger ?? 20}`)
                    ),
                    el('td', { 'data-label': t('table-gamemode'), textContent: p.gamemode || 'Survival' }),
                    el('td', { 'data-label': t('table-playtime'), className: 'playtime-cell', textContent: p.playtime || '00:00:00' })
                );
            });
            tbody.replaceChildren(...rows);
        } catch (_e) {
            tbody.replaceChildren(el('tr', {}, el('td', { colspan: '9', className: 'empty-cell', textContent: 'Could not load players' })));
        }
    }

    document.getElementById('select-all-players').addEventListener('change', (e) => {
        document.querySelectorAll('.player-checkbox').forEach(cb => {
            cb.checked = e.target.checked;
        });
    });

    document.querySelectorAll('[data-player-bulk]').forEach(btn => {
        btn.addEventListener('click', () => {
            const action = btn.getAttribute('data-player-bulk');
            const selected = Array.from(document.querySelectorAll('.player-checkbox:checked'))
                .map(cb => cb.getAttribute('data-name'))
                .filter(Boolean);
            if (selected.length === 0) {
                showToast('Select at least one online player first.', 'error');
                return;
            }
            askConfirm(
                `Confirm ${action.toUpperCase()}`,
                `Apply '${action.toUpperCase()}' to ${selected.join(', ')}?`,
                async () => {
                    try {
                        for (const player of selected) {
                            await apiPostJson('/admpanel/api/players/action', { player, action });
                        }
                        showToast(`Executed ${action.toUpperCase()} on ${selected.length} player(s).`, 'success');
                        loadPlayers();
                    } catch (err) {
                        showToast(err.message, 'error');
                    }
                }
            );
        });
    });

    // Live Playtime Ticker
    setInterval(() => {
        document.querySelectorAll('#players-container tr[data-join-time]').forEach(row => {
            const joinTime = Number(row.getAttribute('data-join-time'));
            if (!joinTime) return;
            const elapsed = Math.max(0, Date.now() - joinTime);
            const s = String(Math.floor(elapsed / 1000) % 60).padStart(2, '0');
            const m = String(Math.floor(elapsed / 60000) % 60).padStart(2, '0');
            const h = String(Math.floor(elapsed / 3600000)).padStart(2, '0');
            const cell = row.querySelector('.playtime-cell');
            if (cell) cell.textContent = `${h}:${m}:${s}`;
        });
    }, 1000);

    // File Manager
    function formatBytes(bytes) {
        const b = Number(bytes || 0);
        if (b < 1024) return `${b} B`;
        if (b < 1024 * 1024) return `${(b / 1024).toFixed(1)} KB`;
        return `${(b / (1024 * 1024)).toFixed(2)} MB`;
    }

    async function previewTextFile(relPath) {
        try {
            const res = await apiFetch(`/admpanel/api/files/content?path=${encodeURIComponent(relPath)}`);
            const data = await res.json();
            if (!res.ok || data.error) {
                showToast(data.error || 'Preview unavailable', 'error');
                return;
            }
            document.getElementById('preview-modal-title').textContent = data.name || relPath;
            document.getElementById('preview-modal-body').textContent = data.content || '';
            document.getElementById('preview-modal').classList.add('show-modal');
        } catch (err) {
            showToast(err.message, 'error');
        }
    }

    async function loadFiles(relPath = '') {
        currentPath = relPath;
        const container = document.getElementById('file-container');
        document.getElementById('file-breadcrumb').textContent = `/${relPath}`;

        try {
            const res = await apiFetch(`/admpanel/api/files?path=${encodeURIComponent(relPath)}`);
            const files = await res.json();
            if (!Array.isArray(files)) {
                showToast(files.error || 'Could not list directory', 'error');
                return;
            }

            const items = [];
            if (relPath) {
                const parentPath = relPath.includes('/') ? relPath.slice(0, relPath.lastIndexOf('/')) : '';
                items.push(
                    el('div', { className: 'file-item dir', onClick: () => loadFiles(parentPath) },
                        el('div', { className: 'file-icon', textContent: '⤴' }),
                        el('div', { className: 'file-info' }, el('div', { className: 'file-name', textContent: '.. (Parent Directory)' }))
                    )
                );
            }

            files.forEach(f => {
                const joinedPath = relPath ? `${relPath}/${f.name}` : f.name;
                const dateStr = f.modified ? new Date(f.modified).toLocaleString() : '-';
                const actionGroup = el('div', { className: 'file-actions' });

                if (!f.isDir) {
                    if (f.previewable) {
                        actionGroup.appendChild(
                            el('button', {
                                type: 'button',
                                className: 'btn btn-sm btn-outline',
                                textContent: 'View',
                                onClick: (ev) => {
                                    ev.stopPropagation();
                                    previewTextFile(joinedPath);
                                }
                            })
                        );
                    }
                    actionGroup.appendChild(
                        el('a', {
                            href: `/admpanel/api/files/download?path=${encodeURIComponent(joinedPath)}`,
                            className: 'btn btn-sm btn-outline',
                            textContent: 'Download'
                        })
                    );
                }

                const row = el('div', {
                    className: `file-item ${f.isDir ? 'dir' : 'file'}`,
                    onClick: f.isDir ? () => loadFiles(joinedPath) : null
                },
                    el('div', { className: 'file-icon' }, f.isDir ? ICONS.folder() : ICONS.file()),
                    el('div', { className: 'file-info' },
                        el('div', { className: 'file-name', textContent: f.name }),
                        el('div', { className: 'file-meta' },
                            el('span', { textContent: f.isDir ? 'DIR' : formatBytes(f.size) }),
                            el('span', { textContent: dateStr }),
                            actionGroup
                        )
                    )
                );
                items.push(row);
            });

            container.replaceChildren(...items);
        } catch (_e) {
            container.replaceChildren(el('div', { className: 'line error', textContent: 'Failed to load server files.' }));
        }
    }

    const fileUploadInput = document.getElementById('file-upload-input');
    document.getElementById('upload-file-btn').addEventListener('click', () => fileUploadInput.click());
    document.getElementById('refresh-files-btn').addEventListener('click', () => loadFiles(currentPath));

    fileUploadInput.addEventListener('change', async () => {
        const file = fileUploadInput.files && fileUploadInput.files[0];
        if (!file) return;
        const formData = new FormData();
        formData.append('file', file);

        try {
            const res = await apiFetch(`/admpanel/api/files/upload?path=${encodeURIComponent(currentPath)}`, {
                method: 'POST',
                body: formData
            });
            const data = await res.json();
            if (!res.ok || data.error) {
                showToast(data.error || 'Upload failed', 'error');
            } else {
                showToast(`Uploaded ${data.fileName}`, 'success');
                loadFiles(currentPath);
            }
        } catch (err) {
            showToast(err.message, 'error');
        } finally {
            fileUploadInput.value = '';
        }
    });

    // Worlds & Dimensions
    async function triggerWorldAction(worldId, action, value) {
        try {
            const data = await apiPostJson('/admpanel/api/worlds/action', { worldId, action, value });
            showToast(data.response || `Updated ${action} -> ${value}`, 'success');
            loadWorlds();
        } catch (err) {
            showToast(err.message, 'error');
        }
    }

    async function loadWorlds() {
        const container = document.getElementById('worlds-container');
        try {
            const res = await apiFetch('/admpanel/api/worlds');
            const worlds = await res.json();
            const cards = worlds.map(w => {
                const weatherPanel = el('div', { className: 'options-panel' },
                    el('div', { className: 'option-btn', textContent: '☀ Clear', onClick: () => triggerWorldAction(w.id, 'weather', 'clear') }),
                    el('div', { className: 'option-btn', textContent: '☁ Rain', onClick: () => triggerWorldAction(w.id, 'weather', 'rain') }),
                    el('div', { className: 'option-btn', textContent: '⚡ Thunder', onClick: () => triggerWorldAction(w.id, 'weather', 'thunder') })
                );
                const timePanel = el('div', { className: 'options-panel' },
                    el('div', { className: 'option-btn', textContent: '☀ Day', onClick: () => triggerWorldAction(w.id, 'time', 'day') }),
                    el('div', { className: 'option-btn', textContent: '✦ Noon', onClick: () => triggerWorldAction(w.id, 'time', 'noon') }),
                    el('div', { className: 'option-btn', textContent: '☾ Night', onClick: () => triggerWorldAction(w.id, 'time', 'night') }),
                    el('div', { className: 'option-btn', textContent: '★ Midnight', onClick: () => triggerWorldAction(w.id, 'time', 'midnight') })
                );
                const diffPanel = el('div', { className: 'options-panel' },
                    el('div', { className: 'option-btn', textContent: '✧ Peaceful', onClick: () => triggerWorldAction(w.id, 'difficulty', 'peaceful') }),
                    el('div', { className: 'option-btn', textContent: '❖ Easy', onClick: () => triggerWorldAction(w.id, 'difficulty', 'easy') }),
                    el('div', { className: 'option-btn', textContent: '⚔ Normal', onClick: () => triggerWorldAction(w.id, 'difficulty', 'normal') }),
                    el('div', { className: 'option-btn', textContent: '☠ Hard', onClick: () => triggerWorldAction(w.id, 'difficulty', 'hard') })
                );

                const allPanels = [weatherPanel, timePanel, diffPanel];
                function toggleSubPanel(targetPanel, btn) {
                    const isOpen = targetPanel.classList.contains('show');
                    allPanels.forEach(p => p.classList.remove('show'));
                    btn.parentElement.querySelectorAll('button').forEach(b => b.classList.remove('active'));
                    if (!isOpen) {
                        targetPanel.classList.add('show');
                        btn.classList.add('active');
                    }
                }

                const btnW = el('button', { type: 'button', textContent: t('btn-weather'), onClick: () => toggleSubPanel(weatherPanel, btnW) });
                const btnT = el('button', { type: 'button', textContent: t('btn-time'), onClick: () => toggleSubPanel(timePanel, btnT) });
                const btnD = el('button', { type: 'button', textContent: t('btn-difficulty'), onClick: () => toggleSubPanel(diffPanel, btnD) });
                const iconBuilder = ICONS[w.icon] || ICONS.custom;

                return el('div', { className: 'world-card' },
                    el('div', { className: 'world-card-top' },
                        el('h4', { textContent: w.name }),
                        el('div', { className: 'world-icon' }, iconBuilder())
                    ),
                    el('div', { className: 'world-stats-grid' },
                        el('div', { className: 'stat-item' }, `${t('stat-players')}: `, el('b', { textContent: w.players ?? 0 })),
                        el('div', { className: 'stat-item' }, `${t('stat-time')}: `, el('b', { textContent: w.time || 'Day' })),
                        el('div', { className: 'stat-item' }, `${t('stat-weather')}: `, el('b', { textContent: w.weather || 'Clear' })),
                        el('div', { className: 'stat-item' }, `${t('stat-difficulty')}: `, el('b', { textContent: w.difficulty || 'Normal' })),
                        el('div', { className: 'stat-item' }, `${t('stat-size')}: `, el('b', { textContent: `${w.sizeMb ?? 0} MB` }))
                    ),
                    el('div', { className: 'world-controls-container' },
                        el('div', { className: 'action-bar' }, btnW, btnT, btnD),
                        weatherPanel,
                        timePanel,
                        diffPanel
                    )
                );
            });
            container.replaceChildren(...cards);
        } catch (_e) {
            container.replaceChildren(el('div', { className: 'line error', textContent: 'Could not load worlds.' }));
        }
    }

    document.getElementById('save-all-worlds-btn').addEventListener('click', () => {
        triggerWorldAction('minecraft:overworld', 'save', 'flush');
    });

    // Mods, Plugins & Datapacks
    async function loadAddons() {
        const container = document.getElementById('plugins-container');
        try {
            const res = await apiFetch('/admpanel/api/mods');
            const addons = await res.json();
            if (!Array.isArray(addons) || addons.length === 0) {
                container.replaceChildren(
                    el('div', { className: 'card', textContent: 'No plugins, mods, or custom datapacks detected in plugins/, mods/, or world/datapacks/.' })
                );
                return;
            }

            const cards = addons.map(a => {
                const isEnabled = Boolean(a.enabled);
                const toggleBtn = el('button', {
                    type: 'button',
                    className: `btn btn-sm ${isEnabled ? 'btn-danger' : 'btn-success'}`,
                    textContent: isEnabled ? 'DISABLE' : 'ENABLE',
                    onClick: async () => {
                        try {
                            await apiPostJson('/admpanel/api/mods/action', {
                                folder: a.folder,
                                name: a.fileName,
                                action: isEnabled ? 'disable' : 'enable'
                            });
                            showToast(`${a.name} ${isEnabled ? 'disabled' : 'enabled'} (restart server to apply).`, 'success');
                            loadAddons();
                        } catch (err) {
                            showToast(err.message, 'error');
                        }
                    }
                });

                return el('div', { className: 'plugin-card' },
                    el('div', { className: 'plugin-header' },
                        el('div', { className: 'plugin-name', textContent: a.name }),
                        el('div', { className: 'plugin-badges' },
                            el('span', { className: 'plugin-kind', textContent: a.kind || 'Addon' }),
                            el('span', { className: 'plugin-version', textContent: a.version || '1.0' })
                        )
                    ),
                    el('div', { className: 'plugin-author', textContent: `by ${a.author || 'Unknown'}` }),
                    el('div', { className: 'plugin-desc', textContent: a.description || '' }),
                    el('div', { className: 'plugin-footer' },
                        el('span', { className: 'plugin-size', textContent: formatBytes(a.size) }),
                        toggleBtn
                    )
                );
            });
            container.replaceChildren(...cards);
        } catch (_e) {
            container.replaceChildren(el('div', { className: 'line error', textContent: 'Failed to load addons.' }));
        }
    }

    document.getElementById('refresh-addons-btn').addEventListener('click', loadAddons);

    // Backups
    async function loadBackups() {
        const tbody = document.getElementById('backups-container');
        try {
            const res = await apiFetch('/admpanel/api/backups');
            const backups = await res.json();
            if (!Array.isArray(backups) || backups.length === 0) {
                tbody.replaceChildren(
                    el('tr', {}, el('td', { colspan: '4', className: 'empty-cell', textContent: 'No world backups yet. Click "Create Backup Now" to archive your world.' }))
                );
                return;
            }

            const rows = backups.map(b => {
                const ts = b.date || b.modified;
                return el('tr', {},
                    el('td', { 'data-label': t('table-filename'), textContent: b.name }),
                    el('td', { 'data-label': t('table-size'), textContent: formatBytes(b.size) }),
                    el('td', { 'data-label': t('table-date'), textContent: ts ? new Date(ts).toLocaleString() : '-' }),
                    el('td', { 'data-label': t('table-actions') },
                        el('a', {
                            href: `/admpanel/api/backups/download?name=${encodeURIComponent(b.name)}`,
                            className: 'btn btn-sm btn-outline',
                            textContent: 'Download'
                        })
                    )
                );
            });
            tbody.replaceChildren(...rows);
        } catch (_e) {
            tbody.replaceChildren(el('tr', {}, el('td', { colspan: '4', className: 'empty-cell', textContent: 'Error loading backups' })));
        }
    }

    document.getElementById('create-backup-btn').addEventListener('click', async () => {
        const btn = document.getElementById('create-backup-btn');
        btn.disabled = true;
        const originalLabel = btn.textContent;
        btn.textContent = 'Creating Backup...';
        try {
            const res = await apiPostJson('/admpanel/api/backups/create');
            showToast(res.fileName ? `Backup created: ${res.fileName}` : 'Backup command triggered.', 'success');
            loadBackups();
        } catch (err) {
            showToast(err.message, 'error');
        } finally {
            btn.disabled = false;
            btn.textContent = originalLabel;
        }
    });

    // Quick Controls & Settings
    document.getElementById('quick-save-btn').addEventListener('click', async () => {
        try {
            const res = await apiPostJson('/admpanel/api/console', { command: 'save-all flush' });
            showToast(res.response || 'Worlds saved.', 'success');
        } catch (err) {
            showToast(err.message, 'error');
        }
    });

    document.getElementById('quick-reload-btn').addEventListener('click', () => {
        askConfirm('Reload Server Datapacks', 'Send "/reload" command to the Minecraft server?', async () => {
            try {
                const res = await apiPostJson('/admpanel/api/console', { command: 'reload' });
                showToast(res.response || 'Reload triggered.', 'success');
            } catch (err) {
                showToast(err.message, 'error');
            }
        });
    });

    function promptStopServer() {
        askConfirm('Stop Minecraft Server', 'Are you sure you want to send "/stop" and gracefully shut down the Minecraft server?', async () => {
            try {
                const res = await apiPostJson('/admpanel/api/console', { command: 'stop' });
                showToast(res.response || 'Stop signal sent to server.', 'success');
            } catch (err) {
                showToast(err.message, 'error');
            }
        });
    }

    document.getElementById('quick-stop-btn').addEventListener('click', promptStopServer);
    document.getElementById('settings-stop-btn').addEventListener('click', promptStopServer);

    document.getElementById('password-form').addEventListener('submit', async (e) => {
        e.preventDefault();
        const currentPassword = document.getElementById('current-password').value;
        const newPassword = document.getElementById('new-password').value;
        try {
            const res = await apiPostJson('/admpanel/api/auth/password', { currentPassword, newPassword });
            if (res.csrfToken) csrfToken = res.csrfToken;
            document.getElementById('current-password').value = '';
            document.getElementById('new-password').value = '';
            showToast('Admin password updated successfully.', 'success');
        } catch (err) {
            showToast(err.message, 'error');
        }
    });

    let intervalsStarted = false;
    function bootDashboard() {
        connectConsoleWebSocket();
        loadOverview();
        loadFiles('');
        if (!intervalsStarted) {
            intervalsStarted = true;
            setInterval(() => {
                if (csrfToken) loadOverview();
            }, 5000);
            setInterval(() => {
                const active = document.querySelector('.nav-links li.active')?.getAttribute('data-section');
                if (csrfToken && active === 'players') loadPlayers();
            }, 10000);
        }
    }

    checkSessionAndBoot();
});
