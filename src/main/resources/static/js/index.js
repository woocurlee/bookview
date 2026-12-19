let currentPage = 1;
let isLoading = false;
let hasMore = document.body.dataset.hasMore !== 'false';

function searchBooks() {
    const query = document.getElementById('searchInput').value.trim();
    if (query) {
        window.location.href = '/books?query=' + encodeURIComponent(query);
    }
}

document.addEventListener('DOMContentLoaded', function() {
    const searchInput = document.getElementById('searchInput');
    if (searchInput) {
        searchInput.addEventListener('keypress', function(e) {
            if (e.key === 'Enter') {
                searchBooks();
            }
        });
    }
});

// 무한 스크롤
async function loadMoreReviews() {
    if (isLoading || !hasMore) return;

    isLoading = true;
    const loadingEl = document.getElementById('loading');
    if (loadingEl) {
        loadingEl.classList.remove('hidden');
    }

    try {
        const data = await API.get(`/api/reviews?page=${currentPage}&size=10`);

        if (data.reviews && data.reviews.length > 0) {
            const container = document.getElementById('reviewsContainer');
            const commentCounts = data.commentCounts || {};
            const contentPreviews = data.contentPreviews || {};
            data.reviews.forEach(review => {
                const reviewCard = createReviewCard(review, contentPreviews[review.id], commentCounts[review.id] || 0);
                container.insertAdjacentHTML('beforeend', reviewCard);
            });
            currentPage++;
            hasMore = data.hasMore;
        } else {
            hasMore = false;
        }

        const endMessageEl = document.getElementById('endMessage');
        if (!hasMore && endMessageEl) {
            endMessageEl.classList.remove('hidden');
        }
    } catch (error) {
        console.error('리뷰 로딩 실패:', error);
    } finally {
        isLoading = false;
        if (loadingEl) {
            loadingEl.classList.add('hidden');
        }
    }
}

// 서버 값은 모두 일반 글자이므로 HTML에 넣기 전에 escapeHtml로 이스케이프한다.
function createReviewCard(review, contentPreview, commentCount = 0) {
    const thumbnail = review.bookThumbnail
        ? coverImgTag(review.bookThumbnail, 'feed-cover', '책 표지')
        : '';

    const stars = createStarRating(review.rating);

    const quote = review.quote
        ? `<div class="feed-quote"><p class="line-clamp-1">${escapeHtml(review.quote)}</p></div>`
        : '';

    return `
        <a href="/r/${encodeURIComponent(review.reviewNo)}" class="block no-underline">
            <div class="feed-card">
                ${thumbnail}
                <div class="feed-copy">
                    <div class="feed-title">${escapeHtml(review.title)}</div>
                    <div class="feed-info">
                        <span>${escapeHtml(review.bookTitle)}</span> -
                        <span>${escapeHtml(review.bookAuthor)}</span>
                    </div>
                    <div class="feed-rating">${escapeHtml(stars)}</div>
                    ${quote}
                    <div class="feed-preview line-clamp-3">${escapeHtml(contentPreview)}</div>
                    <div class="feed-meta">
                        <span>${escapeHtml(formatDate(review.createdAt))}</span>
                        ${review.likeCount > 0 ? `<span class="flex items-center gap-1 text-red-400"><svg xmlns="http://www.w3.org/2000/svg" class="h-4 w-4 fill-current" viewBox="0 0 24 24" stroke="currentColor" stroke-width="1"><path stroke-linecap="round" stroke-linejoin="round" d="M4.318 6.318a4.5 4.5 0 000 6.364L12 20.364l7.682-7.682a4.5 4.5 0 00-6.364-6.364L12 7.636l-1.318-1.318a4.5 4.5 0 00-6.364 0z" /></svg><span>${escapeHtml(review.likeCount)}</span></span>` : ''}
                        ${commentCount > 0 ? `<span class="flex items-center gap-1"><svg xmlns="http://www.w3.org/2000/svg" class="h-4 w-4" fill="none" viewBox="0 0 24 24" stroke="currentColor" stroke-width="1.5"><path stroke-linecap="round" stroke-linejoin="round" d="M7.5 8.25h9m-9 3H12m-9.75 1.51c0 1.6 1.123 2.994 2.707 3.227 1.087.16 2.185.283 3.293.369V21l4.076-4.076a1.526 1.526 0 011.037-.443 48.282 48.282 0 005.68-.494c1.584-.233 2.707-1.626 2.707-3.228V6.741c0-1.602-1.123-2.995-2.707-3.228A48.394 48.394 0 0012 3c-2.392 0-4.744.175-7.043.513C3.373 3.746 2.25 5.14 2.25 6.741v6.018z" /></svg><span>${escapeHtml(commentCount)}</span></span>` : ''}
                    </div>
                </div>
            </div>
        </a>
    `;
}

// 뒤로가기로 돌아오면 첫 페이지만 새로 그려지므로, 보던 카드와 불러온 페이지 수를 방문 기록에 남긴다.
function saveFeedPosition() {
    const cards = [...document.querySelectorAll('#reviewsContainer > a')];
    const card = cards.find(el => el.getBoundingClientRect().bottom > 0);
    if (!card) return;
    history.replaceState({
        feedPages: currentPage,
        feedCard: card.getAttribute('href'),
        feedCardTop: card.getBoundingClientRect().top
    }, '');
}

async function restoreFeedPosition() {
    const saved = history.state;
    const navigation = performance.getEntriesByType('navigation')[0];
    if (navigation?.type !== 'back_forward' || !(saved?.feedPages > 1)) return;

    // 복원 중에 사용자가 직접 움직이면 화면을 옮기지 않는다.
    const userMove = new AbortController();
    ['wheel', 'touchstart', 'keydown', 'mousedown'].forEach(type => {
        window.addEventListener(type, () => userMove.abort(), { passive: true, signal: userMove.signal });
    });

    const findCard = () => [...document.querySelectorAll('#reviewsContainer > a')]
        .find(el => el.getAttribute('href') === saved.feedCard);
    // 그사이 새 글이 올라와 보던 카드가 밀렸으면 한 페이지까지 더 불러온다.
    while (!userMove.signal.aborted && hasMore
        && (currentPage < saved.feedPages || (currentPage === saved.feedPages && !findCard()))) {
        const page = currentPage;
        await loadMoreReviews();
        if (currentPage === page) break;
    }

    const card = findCard();
    if (card && !userMove.signal.aborted) {
        window.scrollBy(0, card.getBoundingClientRect().top - saved.feedCardTop);
    }
    userMove.abort();
}

restoreFeedPosition();
document.addEventListener('click', saveFeedPosition, true);

// 스크롤 이벤트 리스너
let scrollTimeout;
window.addEventListener('scroll', () => {
    if (scrollTimeout) {
        clearTimeout(scrollTimeout);
    }
    scrollTimeout = setTimeout(() => {
        if ((window.innerHeight + window.scrollY) >= document.documentElement.scrollHeight - 300) {
            loadMoreReviews();
        }
        saveFeedPosition();
    }, 100);
});
