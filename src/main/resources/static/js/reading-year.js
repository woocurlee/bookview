// 연도 선택 공통 처리.
// 프로필 카드의 연도 탭과 책장의 연도 칩이 같은 선택을 공유하도록 이벤트로 알린다.
const READING_YEAR_EVENT = 'bookview:reading-year';

// year: 숫자, 전체는 null
function selectReadingYear(year) {
    document.dispatchEvent(new CustomEvent(READING_YEAR_EVENT, { detail: { year } }));
}

document.addEventListener('click', (event) => {
    const trigger = event.target.closest('[data-action="reading-year"]');
    if (!trigger) return;
    selectReadingYear(trigger.dataset.year ? Number(trigger.dataset.year) : null);
});

// 프로필 카드의 연도별 권수 갱신 (카드가 없는 /bookshelf에서는 아무 일도 하지 않는다)
document.addEventListener(READING_YEAR_EVENT, (event) => {
    const section = document.getElementById('profileYears');
    if (!section) return;

    const year = event.detail.year === null ? '' : String(event.detail.year);
    section.querySelectorAll('[data-action="reading-year"]').forEach(tab => {
        const selected = (tab.dataset.year || '') === year; // 전체 탭에는 data-year가 없다
        tab.setAttribute('aria-pressed', String(selected));
        if (!selected) return;

        document.getElementById('profileFinishedCount').textContent = `${tab.dataset.finished}권`;
        // 지난 연도에는 '독서 중' 권수가 없다
        const hasReading = tab.dataset.reading !== undefined;
        document.getElementById('profileReading').classList.toggle('hidden', !hasReading);
        if (hasReading) document.getElementById('profileReadingCount').textContent = `${tab.dataset.reading}권`;
    });
});
