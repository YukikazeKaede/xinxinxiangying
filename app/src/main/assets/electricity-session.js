(function () {
    'use strict';
    if (location.origin !== 'https://ecard.sit.edu.cn') return 'unknown';
    var text = (document.body && document.body.innerText || '').replace(/\s+/g, '');
    return /无权限访问[!！]?|登录已过期|登陆已过期|登录失效|请重新登录/.test(text) ? 'expired' : 'ready';
})();
