// Inscricao de testadores (testadores.html). Arquivo separado porque a CSP do site (nginx.conf) nao permite
// script inline. Envia como formulario urlencoded: e um pedido "simples" para o navegador (sem preflight), e o
// lobby-service so libera a resposta (CORS) para a origem deste site.
(function () {
    'use strict';
    var form = document.getElementById('form-testadores');
    if (!form) return;
    var message = document.getElementById('form-mensagem');
    var button = form.querySelector('button[type="submit"]');

    function show(text, kind) {
        message.textContent = text;
        message.className = 'form-mensagem ' + (kind || '');
    }

    form.addEventListener('submit', function (event) {
        event.preventDefault();
        var nome = form.nome.value.trim().replace(/\s+/g, ' ');
        var email = form.email.value.trim();
        if (nome.length < 3 || nome.length > 100) {
            show('Informe seu nome completo.', 'erro');
            form.nome.focus();
            return;
        }
        if (!form.email.checkValidity() || email.indexOf('@') < 1) {
            show('Informe um e-mail válido.', 'erro');
            form.email.focus();
            return;
        }
        if (!form.consentimento.checked) {
            show('Para se inscrever, confirme que leu a Política de privacidade.', 'erro');
            form.consentimento.focus();
            return;
        }
        var body = new URLSearchParams();
        body.set('nome', nome);
        body.set('email', email);
        body.set('consentimento', 'sim');
        body.set('site', form.site.value);

        button.disabled = true;
        show('Enviando…');
        fetch(form.getAttribute('data-endpoint'), { method: 'POST', body: body })
            .then(function (response) {
                if (response.ok) {
                    form.reset();
                    show('Inscrição recebida! Assim que liberarmos o teste, você recebe o link no e-mail informado.', 'ok');
                    return;
                }
                return response.json().then(
                    function (error) { show(error && error.message ? error.message : 'Não foi possível enviar agora. Tente de novo mais tarde.', 'erro'); },
                    function () { show('Não foi possível enviar agora. Tente de novo mais tarde.', 'erro'); }
                );
            })
            .catch(function () {
                show('Não foi possível falar com o servidor. Verifique sua conexão e tente de novo.', 'erro');
            })
            .then(function () { button.disabled = false; });
    });
})();
