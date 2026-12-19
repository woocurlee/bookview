// 서버 템플릿과 동적 요소가 공유하는 Tailwind 색 단계를 테마 변수에 연결한다.
const bookviewNeutral = {
    50: 'var(--surface)', 100: 'var(--tint)', 200: 'var(--line)', 300: 'var(--line)',
    400: 'var(--muted)', 500: 'var(--muted)', 600: 'var(--muted)',
    700: 'var(--ink)', 800: 'var(--ink)', 900: 'var(--ink)'
};
const bookviewCobalt = {
    50: 'var(--tint)', 100: 'var(--tint)', 200: 'var(--line)', 300: 'var(--chart)',
    400: 'var(--accent)', 500: 'var(--accent)', 600: 'var(--accent-hover)',
    700: 'var(--accent-hover)', 800: 'var(--ink)', 900: 'var(--ink)'
};

tailwind.config = {
    theme: {
        extend: {
            colors: { stone: bookviewNeutral, gray: bookviewNeutral, amber: bookviewCobalt, blue: bookviewCobalt, yellow: { 400: 'var(--accent)' } },
            maxWidth: { '7xl': '974px' },
            borderRadius: { md: 'var(--radius)', lg: 'var(--radius)', xl: 'var(--radius)', '2xl': 'var(--radius)' },
            boxShadow: { sm: 'none', md: 'none', lg: '0 0 0 1px var(--line)', '2xl': 'var(--cover-shadow)' }
        }
    }
};
