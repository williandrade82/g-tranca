// Link de amigo (amigo.html, §18.9 do definition.md). O codigo vem depois do "#": o navegador nao o manda a este
// servidor. Arquivo separado porque a CSP do site (nginx.conf) nao permite script inline.
(function () {
    'use strict';
    window.addEventListener('hashchange', function () { location.reload(); });
    var code = location.hash.slice(1).trim().toUpperCase();
    // O mesmo alfabeto do servidor: sem 0/O, 1/I/L.
    if (!/^[A-HJKMNP-Z2-9]{6}$/.test(code)) {
        document.getElementById('sem-codigo').hidden = false;
        return;
    }
    document.getElementById('codigo').textContent = code;
    document.getElementById('abrir').href = 'trancabot://amigo/' + code;
    document.getElementById('com-codigo').hidden = false;
})();
