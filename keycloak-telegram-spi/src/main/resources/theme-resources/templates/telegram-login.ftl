<#import "template.ftl" as layout>
<@layout.registrationLayout displayMessage=true displayInfo=false; section>
    <#if section = "header">
        Войти через Telegram
    <#elseif section = "form">
        <style>
            .tg-auth-container {
                text-align: center;
                padding: 24px 0;
            }
            .tg-auth-container h3 {
                margin-bottom: 8px;
                color: #333;
            }
            .tg-auth-subtitle {
                color: #888;
                font-size: 14px;
                margin-bottom: 24px;
            }
            #qr-code {
                display: inline-block;
                padding: 16px;
                background: #fff;
                border-radius: 12px;
                box-shadow: 0 2px 12px rgba(0,0,0,0.08);
                margin-bottom: 24px;
            }
            #qr-code canvas {
                display: block;
            }
            .tg-btn {
                display: inline-block;
                padding: 14px 32px;
                background: #0088cc;
                color: #fff !important;
                border: none;
                border-radius: 8px;
                font-size: 16px;
                font-weight: 500;
                text-decoration: none;
                cursor: pointer;
                transition: background 0.2s;
            }
            .tg-btn:hover {
                background: #006da3;
                text-decoration: none;
                color: #fff;
            }
            .tg-link {
                display: block;
                margin-top: 12px;
                color: #0088cc;
                font-size: 13px;
                word-break: break-all;
            }
            .tg-status {
                margin-top: 24px;
                padding: 16px;
                border-radius: 8px;
                background: #f0f7ff;
                color: #555;
            }
            .tg-status .spinner {
                display: inline-block;
                width: 18px;
                height: 18px;
                border: 2px solid #0088cc;
                border-top-color: transparent;
                border-radius: 50%;
                animation: spin 0.8s linear infinite;
                vertical-align: middle;
                margin-right: 8px;
            }
            @keyframes spin {
                to { transform: rotate(360deg); }
            }
            .tg-expired {
                display: none;
                margin-top: 24px;
                padding: 16px;
                border-radius: 8px;
                background: #fff3f3;
                color: #c0392b;
            }
            .tg-retry {
                display: inline-block;
                margin-top: 12px;
                padding: 10px 24px;
                background: #e74c3c;
                color: #fff !important;
                border-radius: 6px;
                text-decoration: none;
                font-size: 14px;
            }
            .tg-retry:hover {
                background: #c0392b;
            }
            .tg-divider {
                margin: 16px 0;
                color: #bbb;
                font-size: 13px;
            }
        </style>

        <div class="tg-auth-container">
            <h3>Отсканируйте QR-код</h3>
            <p class="tg-auth-subtitle">или перейдите по ссылке ниже</p>

            <div id="qr-code"></div>

            <div>
                <a href="${telegramBotLink}" target="_blank" class="tg-btn">
                    Открыть Telegram
                </a>
            </div>

            <a href="${telegramBotLink}" target="_blank" class="tg-link">
                ${telegramBotLink}
            </a>

            <div id="auth-status" class="tg-status">
                <span class="spinner"></span>
                Ожидание подтверждения...
            </div>

            <div id="auth-expired" class="tg-expired">
                <p>Время ожидания истекло. Попробуйте ещё раз.</p>
                <a href="${url.loginUrl}" class="tg-retry">Попробовать снова</a>
            </div>
        </div>

        <form id="telegram-auth-form" action="${url.loginAction}" method="post" style="display:none;">
            <input type="hidden" name="session_token" value="${sessionToken}" />
        </form>

        <script src="https://cdnjs.cloudflare.com/ajax/libs/qrcodejs/1.0.0/qrcode.min.js"></script>
        <script>
            (function() {
                new QRCode(document.getElementById('qr-code'), {
                    text: '${telegramBotLink}',
                    width: 220,
                    height: 220,
                    colorDark: '#000000',
                    colorLight: '#ffffff',
                    correctLevel: QRCode.CorrectLevel.M
                });

                var statusEl = document.getElementById('auth-status');
                var expiredEl = document.getElementById('auth-expired');
                var formEl = document.getElementById('telegram-auth-form');
                var pollUrl = '${authServiceUrl}/api/auth/status/${sessionToken}';
                var intervalMs = 2000;

                var poller = setInterval(function() {
                    fetch(pollUrl)
                        .then(function(r) { return r.json(); })
                        .then(function(data) {
                            if (data.status === 'completed') {
                                clearInterval(poller);
                                statusEl.innerHTML = '<strong>Авторизация подтверждена! Перенаправление...</strong>';
                                formEl.submit();
                            } else if (data.status === 'expired') {
                                clearInterval(poller);
                                statusEl.style.display = 'none';
                                expiredEl.style.display = 'block';
                            }
                        })
                        .catch(function(err) {
                            console.error('Telegram auth poll error:', err);
                        });
                }, intervalMs);
            })();
        </script>
    </#if>
</@layout.registrationLayout>
