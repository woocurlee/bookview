// 리뷰 상세 페이지 스크립트
// 저장 시 location.replace로 편집 화면이 기록에서 사라지므로 유입 경로도 확인한다.
function isReviewEditor(url) {
    return url?.origin === location.origin && /^\/(write-review|r\/[^/]+\/edit)\/?$/.test(url.pathname);
}

document.getElementById('reviewBack').addEventListener('click', (event) => {
    if (event.button !== 0 || event.ctrlKey || event.metaKey || event.shiftKey || event.altKey) return;

    const referrer = document.referrer ? new URL(document.referrer) : null;
    if (isReviewEditor(referrer)) return;

    const navigation = window.navigation;
    if (!navigation) {
        // 이전 기록을 검증할 수 없는 브라우저에서는 같은 사이트 주소로만 이동한다.
        if (history.length > 1 && referrer?.origin === location.origin) {
            event.preventDefault();
            location.assign(referrer.href);
        }
        return;
    }

    const previous = navigation.entries()[navigation.currentEntry.index - 1];
    if (!previous?.url) return;
    const url = new URL(previous.url);
    if (url.origin !== location.origin || isReviewEditor(url)) return;

    event.preventDefault();
    history.back();
});


async function deleteReview(button) {
    if (!Alert.confirm('정말로 이 리뷰를 삭제하시겠습니까?')) {
        return;
    }

    try {
        await API.delete(`/api/reviews/${button.dataset.reviewId}`);
        Alert.success('리뷰가 삭제되었습니다.');
        window.location.href = '/';
    } catch (error) {
        console.log(error);
        Alert.error('리뷰 삭제에 실패했습니다.');
    }
}

function toggleMenu() {
    document.getElementById('dropdownMenu').classList.toggle('hidden');
}

document.addEventListener('click', (event) => {
    const menuButton = document.getElementById('reviewMenuButton');
    const menu = document.getElementById('dropdownMenu');

    if (menuButton && menuButton.contains(event.target)) {
        toggleMenu();
    } else if (menu && !menu.contains(event.target)) {
        menu.classList.add('hidden');
    }

    const trigger = event.target.closest('[data-action]');
    if (trigger && trigger.dataset.action === 'review-delete') {
        deleteReview(trigger);
    }
});
