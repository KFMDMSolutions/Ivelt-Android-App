(function () {
    'use strict';
    if (!document.getElementById('page-body')) return; // not the forum, e.g. Cloudflare's check page

    const SETTING_KEY = 'whoLiked';
    const PROFILE_BY_NAME = '/forum/memberlist.php?mode=viewprofile&un=';
    const SCREEN_MARGIN = 6;

    let openList = null;

    function init() {


       if(android.isWhoLikedEnabled()){
            document.querySelectorAll('.post-buttons .postlove-li').forEach(syncArrow);

            // A like or unlike turns the icon into .liked/.like (postlove's own script): the arrow
            // comes on a post liked from 0, and goes when the last like is taken back
            new MutationObserver((mutations) => {
                const changed = new Set();
                mutations.forEach((mutation) => {
                    const likeItem = mutation.target.closest && mutation.target.closest('.post-buttons .postlove-li');
                    if (likeItem) changed.add(likeItem);
                });
                changed.forEach(syncArrow);
            }).observe(document.getElementById('page-body'), { attributes: true, attributeFilter: ['class', 'title'], subtree: true });

            // Capturing, since phpBB's dropdown buttons (like the ⋯ menu on a phone) stop their
            // clicks from reaching the page, and the list would stay open over the dropdown
            document.addEventListener('click', (event) => {
                const arrow = event.target.closest('.ih-likes-arrow');
                if (arrow) toggleList(arrow.closest('.postlove-li'));
                else if (openList && !openList.contains(event.target)) closeList();
            }, true);
            document.addEventListener('keydown', (event) => {
                if (event.key === 'Escape') closeList();
            });
       }
    }

    // The arrow is there only while somebody liked the post, me included
    function syncArrow(likeItem) {
        const count = likeItem.querySelector('.postlove-count');
        const likeButton = likeItem.querySelector('.postlove-button');
        if (!count || !likeButton) return;
        const names = withMyLike(readLikes(count).names, likeItem);
        const arrow = likeItem.querySelector('.ih-likes-arrow');
        if (names.length && !arrow) addArrow(likeItem, likeButton);
        else if (!names.length && arrow) {
            if (openList && openList.parentElement === likeItem) closeList();
            arrow.remove();
            likeItem.classList.remove('ih-likes-joined');
        }
    }

    function addArrow(likeItem, likeButton) {
        const arrow = document.createElement('button');
        arrow.type = 'button';
        arrow.className = 'button button-icon-only ih-likes-arrow';
        arrow.title = 'ווער האט באדאנקט';
        arrow.setAttribute('aria-expanded', 'false');
        arrow.innerHTML = '<i class="icon fa-caret-down" aria-hidden="true"></i>';
        likeButton.after(arrow);
        likeItem.classList.add('ih-likes-joined');
    }

    function readLikes(count) {
        const title = count.getAttribute('title') || '';
        const colon = title.indexOf(':');
        if (colon < 0) return { heading: '', names: [] };
        return {
            heading: title.slice(0, colon).trim(),
            names: title.slice(colon + 1).split(', ').map((name) => name.trim()).filter(Boolean)
        };
    }

    function toggleList(likeItem) {
        const wasOpen = openList && openList.parentElement === likeItem;
        closeList();
        if (wasOpen) return;

        const likes = readLikes(likeItem.querySelector('.postlove-count'));
        const names = withMyLike(likes.names, likeItem);

        const list = document.createElement('div');
        list.className = 'ih-likes';
        const heading = document.createElement('div');
        heading.className = 'ih-likes-heading';
        heading.textContent = `${likes.heading || 'באדאנקט דורך'} (${names.length})`;
        const links = document.createElement('div');
        links.className = 'ih-likes-names';
        names.forEach((name) => {
            const link = document.createElement('a');
            link.href = PROFILE_BY_NAME + encodeURIComponent(name);
            link.textContent = name;
            links.appendChild(link);
        });
        list.append(heading, links);

        likeItem.appendChild(list);
        keepOnScreen(list);
        likeItem.querySelector('.ih-likes-arrow').setAttribute('aria-expanded', 'true');
        openList = list;
    }

    // On a phone the list, which starts at the like button, can stick out of the screen: it's moved
    // back in, and is never wider than the screen
    function keepOnScreen(list) {
        const viewWidth = document.documentElement.clientWidth;
        list.style.maxWidth = `${viewWidth - 2 * SCREEN_MARGIN}px`;
        const rect = list.getBoundingClientRect();
        const shift = Math.min(0, viewWidth - SCREEN_MARGIN - rect.right) || Math.max(0, SCREEN_MARGIN - rect.left);
        if (shift) list.style.left = `${shift}px`;
    }

    function withMyLike(names, likeItem) {
        const me = document.querySelector('.header-avatar .username, .header-avatar .username-coloured');
        const icon = likeItem.querySelector('.like, .liked');
        if (!me || !icon) return names;

        const myName = (me.dataset.name || me.textContent).trim();
        const liked = icon.classList.contains('liked');
        if (liked && !names.includes(myName)) return [...names, myName];
        if (!liked) return names.filter((name) => name !== myName);
        return names;
    }

    function closeList() {
        if (!openList) return;
        openList.parentElement.querySelector('.ih-likes-arrow').setAttribute('aria-expanded', 'false');
        openList.remove();
        openList = null;
    }

    init();
})();
