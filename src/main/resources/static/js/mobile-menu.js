function toggleMobileMenu() {
    const menu = document.getElementById('mobileMenu');
    const overlay = document.getElementById('mobileMenuOverlay');
    if (menu.classList.contains('-translate-x-full')) {
        menu.classList.remove('-translate-x-full', 'invisible');
        menu.classList.add('translate-x-0');
        overlay.classList.remove('hidden');
    } else {
        // 화면 밖으로 옮기기만 하면 넘친 글자나 그림자가 비칠 수 있어 닫힌 메뉴는 보이지 않게 한다
        menu.classList.add('-translate-x-full', 'invisible');
        menu.classList.remove('translate-x-0');
        overlay.classList.add('hidden');
    }
}

function openLogoutModal() {
    document.getElementById('logoutModal').classList.remove('hidden');
}

function closeLogoutModal() {
    document.getElementById('logoutModal').classList.add('hidden');
}

document.addEventListener('click', (event) => {
    const trigger = event.target.closest('[data-action]');
    if (!trigger) return;

    switch (trigger.dataset.action) {
        case 'menu-toggle':
            toggleMobileMenu();
            break;
        case 'menu-logout-open':
            openLogoutModal();
            break;
        case 'menu-logout-close':
            closeLogoutModal();
            break;
    }
});
