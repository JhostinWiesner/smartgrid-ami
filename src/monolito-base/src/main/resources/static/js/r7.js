// Vista R7: lanza el análisis (POST con CSRF) y muestra críticos y balance de una ejecución.
(function () {
    'use strict';
    var token = document.querySelector('meta[name=_csrf]').content;
    var cabecera = document.querySelector('meta[name=_csrf_header]').content;

    function llenar(tabla, filas, columnas) {
        var cuerpo = document.querySelector(tabla + ' tbody');
        cuerpo.textContent = '';
        filas.forEach(function (f) {
            var tr = document.createElement('tr');
            columnas.forEach(function (c) {
                var td = document.createElement('td');
                td.textContent = f[c] === null || f[c] === undefined ? '' : f[c];
                tr.appendChild(td);
            });
            cuerpo.appendChild(tr);
        });
    }

    document.getElementById('lanzar').addEventListener('click', function () {
        var h = {}; h[cabecera] = token;
        fetch('/api/v1/analisis', { method: 'POST', headers: h, credentials: 'same-origin' }).then(function (r) {
            document.getElementById('aviso').textContent = r.status === 202 ? 'Análisis lanzado; recargue para ver el estado.'
                : r.status === 409 ? 'Ya hay un análisis en curso.' : 'No se pudo lanzar (' + r.status + ').';
        });
    });

    document.querySelectorAll('button.ver').forEach(function (b) {
        b.addEventListener('click', function () {
            var base = '/api/v1/analisis/' + b.dataset.id;
            fetch(base + '/criticos', { credentials: 'same-origin' }).then(function (r) { return r.json(); }).then(function (j) {
                llenar('#criticos', j.criticos, ['tipo_elemento', 'elemento_id', 'primer_mes', 'meses_alto_riesgo']);
            });
            fetch(base + '/balance', { credentials: 'same-origin' }).then(function (r) { return r.json(); }).then(function (j) {
                var altos = j.filas.filter(function (f) { return (f.clasificacion || '').indexOf('ALTO RIESGO') === 0; });
                llenar('#balance', altos, ['mes', 'transformador_id', 'energia_inyectada_kwh', 'energia_registrada_kwh',
                    'perdidas_kwh', 'porcentaje_perdidas', 'clasificacion']);
            });
        });
    });
}());
