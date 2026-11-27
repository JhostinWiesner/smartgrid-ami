// Consola R4 distribuida: mapa Leaflet + SSE (/api/v1/estado/stream) alimentado por Observer Ice.
(function () {
    'use strict';
    var el = document.getElementById('mapa');
    var CFG = {
        tiles: el.dataset.tiles, atribucion: el.dataset.atribucion,
        polling: parseInt(el.dataset.polling, 10) || 5000,
        login: el.dataset.login, api: el.dataset.api,
        stream: el.dataset.api + '/stream'
    };
    var COLOR = { NORMAL: '#1b873f', ADVERTENCIA: '#c77700', CORTE: '#c62828', SOSPECHA_FRAUDE: '#7b1fa2' };
    var CLASE = { NORMAL: 'normal', ADVERTENCIA: 'advertencia', CORTE: 'corte', SOSPECHA_FRAUDE: 'sospecha' };
    var TEXTO = { NORMAL: 'Normal', ADVERTENCIA: 'Advertencia', CORTE: 'Corte', SOSPECHA_FRAUDE: 'Sospecha de fraude' };
    var SEVERIDAD = { NORMAL: 0, ADVERTENCIA: 1, SOSPECHA_FRAUDE: 2, CORTE: 3 };

    var mapa = L.map('mapa').setView([3.43, -76.52], 12);
    if (CFG.tiles) {
        L.tileLayer(CFG.tiles, { maxZoom: 19, attribution: CFG.atribucion }).addTo(mapa);
    }
    var marcadores = {};
    var ajustado = false;

    function hora(iso) {
        if (!iso) { return '—'; }
        return new Date(iso).toLocaleString('es-CO', { timeZone: 'America/Bogota', hour12: false });
    }

    function dibujar(vista, modo) {
        var circuitos = document.getElementById('circuitos');
        var novedades = document.querySelector('#novedades tbody');
        circuitos.textContent = '';
        novedades.textContent = '';
        var puntos = [];
        var conNovedad = [];
        vista.circuitos.forEach(function (c) {
            var fila = document.createElement('div');
            fila.className = 'circuito';
            var nombre = document.createElement('div');
            nombre.textContent = c.id;
            var zona = document.createElement('div');
            zona.className = 'zona';
            zona.textContent = c.zona;
            nombre.appendChild(zona);
            var etiqueta = document.createElement('span');
            etiqueta.className = 'estado-etiqueta ' + CLASE[c.estado];
            etiqueta.textContent = TEXTO[c.estado];
            fila.appendChild(nombre);
            fila.appendChild(etiqueta);
            circuitos.appendChild(fila);

            c.transformadores.forEach(function (t) {
                var pos = [t.latitud, t.longitud];
                puntos.push(pos);
                var m = marcadores[t.id];
                var opciones = { radius: t.estado === 'NORMAL' ? 6 : 9, color: '#fff', weight: 1.5,
                    fillColor: COLOR[t.estado], fillOpacity: 0.9 };
                if (!m) {
                    m = L.circleMarker(pos, opciones).addTo(mapa);
                    marcadores[t.id] = m;
                } else {
                    m.setStyle(opciones);
                    m.setRadius(opciones.radius);
                }
                m.bindPopup('<strong>' + t.id + '</strong> · ' + c.id + '<br>' + (t.barrio || '') + '<br>' +
                    t.capacidadKva + ' kVA<br><b>' + TEXTO[t.estado] + '</b>' +
                    (t.desde ? '<br>desde ' + hora(t.desde) : ''));
                if (t.estado !== 'NORMAL') { conNovedad.push(t); }
            });
        });
        conNovedad.sort(function (a, b) { return SEVERIDAD[b.estado] - SEVERIDAD[a.estado] || a.id.localeCompare(b.id); });
        conNovedad.forEach(function (t) {
            var tr = document.createElement('tr');
            [t.id, TEXTO[t.estado], hora(t.desde)].forEach(function (txt, i) {
                var td = document.createElement('td');
                td.textContent = txt;
                if (i === 1) { td.style.color = COLOR[t.estado]; td.style.fontWeight = '600'; }
                tr.appendChild(td);
            });
            novedades.appendChild(tr);
        });
        if (!conNovedad.length) {
            var vacio = document.createElement('tr');
            var td = document.createElement('td');
            td.colSpan = 3;
            td.textContent = 'Sin novedades';
            vacio.appendChild(td);
            novedades.appendChild(vacio);
        }
        if (!ajustado && puntos.length) {
            mapa.fitBounds(puntos, { padding: [30, 30] });
            ajustado = true;
        }
        document.getElementById('actualizado').textContent = 'Actualizado ' + hora(vista.generadoEn) + ' (' + modo + ')';
    }

    function consultarFallback() {
        fetch(CFG.api, { credentials: 'same-origin', headers: { 'Accept': 'application/json' } })
            .then(function (r) {
                if (r.status === 401 || r.status === 403) {
                    window.location.href = CFG.login;
                    return null;
                }
                return r.ok ? r.json() : null;
            })
            .then(function (vista) { if (vista) { dibujar(vista, 'snapshot'); } })
            .catch(function () {
                document.getElementById('actualizado').textContent = 'Sin conexión con el servidor; reintentando…';
            });
    }

    consultarFallback();
    if (typeof EventSource !== 'undefined') {
        var es = new EventSource(CFG.stream, { withCredentials: true });
        es.addEventListener('estado', function (ev) {
            try {
                dibujar(JSON.parse(ev.data), 'SSE');
            } catch (e) { }
        });
        es.onerror = function () {
            document.getElementById('actualizado').textContent = 'Reconectando stream SSE…';
        };
    } else {
        setInterval(consultarFallback, CFG.polling);
    }
}());
