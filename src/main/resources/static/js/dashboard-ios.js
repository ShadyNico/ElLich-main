/*
 * CONTEXTO INICIAL
 * Interactividad del tablero iOS (/admin/dashboard): navegacion por pestañas desde el menu
 * lateral (el menu conmuta la seccion visible, sin scroll largo), modo oscuro persistente,
 * hoja de detalle de dispositivo, filtro de alertas por tipo y graficos Chart.js.
 * Lee las series desde bloques <script type="application/json"> con JSON.parse (no ejecuta HTML).
 */
(function () {
    'use strict';
    var root = document.documentElement;

    // --- Modo oscuro ---
    var btnTheme = document.getElementById('btnTheme');
    if (btnTheme) btnTheme.addEventListener('click', function () {
        var dark = root.getAttribute('data-theme') === 'dark';
        if (dark) { root.removeAttribute('data-theme'); localStorage.setItem('ios-theme', 'light'); }
        else { root.setAttribute('data-theme', 'dark'); localStorage.setItem('ios-theme', 'dark'); }
    });

    // --- Barra lateral ---
    var sidebar = document.getElementById('sidebar');
    var overlay = document.getElementById('overlay');
    var btnMenu = document.getElementById('btnMenu');
    function abrir() { sidebar.classList.add('open'); overlay.classList.add('open'); }
    function cerrar() { sidebar.classList.remove('open'); overlay.classList.remove('open'); }
    if (btnMenu) btnMenu.addEventListener('click', abrir);
    if (overlay) overlay.addEventListener('click', cerrar);

    // --- Navegación por pestañas (el menú conmuta la sección) ---
    var navs = document.querySelectorAll('.sidebar a.nav');
    var tabs = document.querySelectorAll('.tab');
    var titulos = { resumen: 'Resumen', dispositivos: 'Dispositivos en la red',
                    alertas: 'Alertas y logs', logs: 'Últimos registros' };
    function mostrarPestana(nombre) {
        var hay = false;
        tabs.forEach(function (t) { var on = t.dataset.tab === nombre; t.classList.toggle('is-active', on); if (on) hay = true; });
        if (!hay) { nombre = 'resumen'; tabs.forEach(function (t) { t.classList.toggle('is-active', t.dataset.tab === 'resumen'); }); }
        navs.forEach(function (a) { a.classList.toggle('active', a.dataset.tab === nombre); });
        var tt = document.getElementById('tabTitle'); if (tt) tt.textContent = titulos[nombre] || nombre;
        localStorage.setItem('ios-tab', nombre);
    }
    navs.forEach(function (a) {
        a.addEventListener('click', function (e) { e.preventDefault(); mostrarPestana(a.dataset.tab); cerrar(); });
    });
    // Restaurar la última pestaña elegida (se conserva al cambiar el filtro de tiempo).
    mostrarPestana(localStorage.getItem('ios-tab') || 'resumen');

    // --- Hoja de detalle de dispositivo ---
    var sheetOverlay = document.getElementById('sheetOverlay');
    function campo(id, valor) { document.getElementById(id).textContent = (valor && valor.length) ? valor : '—'; }
    document.querySelectorAll('.ver-detalle').forEach(function (btn) {
        btn.addEventListener('click', function () {
            var d = btn.dataset;
            document.getElementById('sheetHost').textContent = d.host || 'Dispositivo';
            campo('sheetIp', d.ip);
            campo('sheetCpu', d.cpu ? d.cpu + ' %' : '');
            campo('sheetRam', d.ram ? d.ram + ' %' : '');
            campo('sheetTs', d.ts);
            campo('sheetReg', d.reg);
            sheetOverlay.classList.add('open');
        });
    });
    function cerrarSheet() { sheetOverlay.classList.remove('open'); }
    var sheetClose = document.getElementById('sheetClose');
    if (sheetClose) sheetClose.addEventListener('click', cerrarSheet);
    if (sheetOverlay) sheetOverlay.addEventListener('click', function (e) { if (e.target === sheetOverlay) cerrarSheet(); });
    document.addEventListener('keydown', function (e) { if (e.key === 'Escape') { cerrarSheet(); cerrar(); } });

    // --- Filtro de alertas por tipo ---
    var chips = document.querySelectorAll('.chip');
    chips.forEach(function (chip) {
        chip.addEventListener('click', function () {
            chips.forEach(function (c) { c.classList.remove('active'); });
            chip.classList.add('active');
            var filtro = chip.dataset.filtro;
            document.querySelectorAll('#listaAlertas li[data-tipo]').forEach(function (li) {
                li.style.display = (filtro === 'ALL' || li.dataset.tipo === filtro) ? '' : 'none';
            });
        });
    });

    // --- Gráficos ---
    function leer(id) { var el = document.getElementById(id); try { return JSON.parse((el && el.textContent) || '[]'); } catch (e) { return []; } }
    var txt = getComputedStyle(root).getPropertyValue('--text-2').trim() || '#6E6E73';
    var azul = getComputedStyle(root).getPropertyValue('--ios-blue').trim() || '#007AFF';

    var labelsDisp = leer('labelsDispositivos'), datosDisp = leer('datosDispositivos');
    if (labelsDisp.length && window.Chart) {
        new Chart(document.getElementById('graficoDispositivos'), {
            type: 'bar',
            data: { labels: labelsDisp, datasets: [{ label: 'Registros', data: datosDisp, backgroundColor: azul, borderRadius: 8, maxBarThickness: 46 }] },
            options: { responsive: true, plugins: { legend: { display: false } },
                scales: { x: { grid: { display: false }, ticks: { color: txt } },
                          y: { beginAtZero: true, ticks: { precision: 0, color: txt }, grid: { color: 'rgba(120,120,128,0.15)' } } } }
        });
    }
    var labelsT = leer('labelsTiempo'), cpu = leer('serieCpu'), ram = leer('serieRam');
    if (labelsT.length && window.Chart) {
        new Chart(document.getElementById('graficoTiempo'), {
            type: 'line',
            data: { labels: labelsT, datasets: [
                { label: 'CPU %', data: cpu, borderColor: '#FF3B30', backgroundColor: 'rgba(255,59,48,0.08)', tension: 0.4, fill: true, pointRadius: 2, spanGaps: true },
                { label: 'RAM %', data: ram, borderColor: '#34C759', backgroundColor: 'rgba(52,199,89,0.08)', tension: 0.4, fill: true, pointRadius: 2, spanGaps: true }
            ] },
            options: { responsive: true, plugins: { legend: { labels: { color: txt, usePointStyle: true, boxWidth: 8 } } },
                scales: { x: { grid: { display: false }, ticks: { color: txt, maxTicksLimit: 6 } },
                          y: { beginAtZero: true, suggestedMax: 100, ticks: { color: txt }, grid: { color: 'rgba(120,120,128,0.15)' } } } }
        });
    }
})();
