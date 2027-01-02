package com.fleethub.tracker.web

/**
 * Enables native-feeling touch panning, pinch-to-zoom, and double-tap zoom
 * inside legacy desktop map widgets (such as OpenLayers 2 used by GeoTrackers
 * Trip History), while keeping page scrolling and zooming intact everywhere
 * outside the map container (tables, headers, sidebars, date inputs).
 *
 * Uses a single delegated capture-phase touch listener with zero polling,
 * zero timers, and zero MutationObservers (negligible battery overhead).
 * Never injected on login or Cloudflare verification pages.
 */
object MapTouchHelper {

    val installMapTouchFixScript: String = """
        (function() {
            var STYLE_ID = '__fleethub_map_touch_style';
            var MAP_SELECTOR = '.olMapViewport, .olMap, [id^="OpenLayers_Map_"]';
            var CONTROL_SELECTOR = [
                '.olControlPanZoomBar',
                '.olControlPanZoom',
                '.olControlZoom',
                '.olControlZoomIn',
                '.olControlZoomOut',
                '.olControlLayerSwitcher',
                '.olControlAttribution',
                '.olControlScaleLine',
                '.olPopup',
                '.olPopupContent',
                '[id*="PanZoom" i]',
                '[id*="zoomin" i]',
                '[id*="zoomout" i]',
                '[id*="LayerSwitcher" i]',
                'a', 'button', 'input', 'select', 'textarea', 'label'
            ].join(', ');

            function injectCss(doc) {
                if (!doc || !doc.head || doc.getElementById(STYLE_ID)) return;
                var style = doc.createElement('style');
                style.id = STYLE_ID;
                style.type = 'text/css';
                style.textContent =
                    '.olMap, .olMapViewport, [id^="OpenLayers_Map_"] { ' +
                        'touch-action: none !important; ' +
                        'overscroll-behavior: none !important; ' +
                    '} ' +
                    '.olControlPanZoomBar, .olControlPanZoom, .olControlLayerSwitcher, .olPopup, .olPopupContent { ' +
                        'touch-action: manipulation !important; ' +
                    '}';
                doc.head.appendChild(style);
            }

            function findOpenLayersMap(win) {
                if (win.__fleethubOlMapCache &&
                    typeof win.__fleethubOlMapCache.zoomIn === 'function' &&
                    typeof win.__fleethubOlMapCache.zoomOut === 'function') {
                    return win.__fleethubOlMapCache;
                }
                var preferred = ['map', 'olMap', 'OLMap', 'gtMap', 'vehicleMap', 'historyMap'];
                for (var i = 0; i < preferred.length; i++) {
                    try {
                        var cand = win[preferred[i]];
                        if (cand && typeof cand.zoomIn === 'function' && typeof cand.zoomOut === 'function' &&
                            (typeof cand.pan === 'function' || typeof cand.setCenter === 'function')) {
                            win.__fleethubOlMapCache = cand;
                            return cand;
                        }
                    } catch (e) {}
                }
                try {
                    var keys = Object.keys(win);
                    for (var j = 0; j < keys.length; j++) {
                        var k = keys[j];
                        if (k.indexOf('webkit') === 0 || k === 'parent' || k === 'top' || k === 'self' || k === 'frames') continue;
                        var obj = null;
                        try { obj = win[k]; } catch (e) { continue; }
                        if (obj && typeof obj === 'object' &&
                            typeof obj.zoomIn === 'function' &&
                            typeof obj.zoomOut === 'function' &&
                            (typeof obj.pan === 'function' || typeof obj.moveByPx === 'function')) {
                            win.__fleethubOlMapCache = obj;
                            return obj;
                        }
                    }
                } catch (e) {}
                return null;
            }

            function findZoomButton(mapEl, isZoomIn) {
                var root = mapEl ? (mapEl.closest('.olMap, [id^="OpenLayers_Map_"]') || mapEl) : null;
                if (!root) return null;
                var selector = isZoomIn
                    ? '.olControlZoomIn, [id$="_zoomin"], [id*="zoomin" i], img[src*="zoom-plus" i], [title*="zoom in" i]'
                    : '.olControlZoomOut, [id$="_zoomout"], [id*="zoomout" i], img[src*="zoom-minus" i], [title*="zoom out" i]';
                return root.querySelector(selector);
            }

            function triggerMapZoom(win, mapEl, isZoomIn, cx, cy) {
                var olMap = findOpenLayersMap(win);
                if (olMap) {
                    try {
                        if (isZoomIn) olMap.zoomIn(); else olMap.zoomOut();
                        return true;
                    } catch (e) {}
                }
                var btn = findZoomButton(mapEl, isZoomIn);
                if (btn) {
                    try {
                        btn.click();
                        return true;
                    } catch (e) {}
                }
                try {
                    var target = mapEl || win.document.body;
                    var wheelEvt = new win.WheelEvent('wheel', {
                        deltaY: isZoomIn ? -120 : 120,
                        deltaMode: 0,
                        clientX: cx,
                        clientY: cy,
                        bubbles: true,
                        cancelable: true,
                        view: win
                    });
                    target.dispatchEvent(wheelEvt);
                    return true;
                } catch (e) {}
                return false;
            }

            function makeMouseEvent(win, type, clientX, clientY, screenX, screenY, buttons) {
                return new win.MouseEvent(type, {
                    bubbles: true,
                    cancelable: true,
                    view: win,
                    clientX: clientX,
                    clientY: clientY,
                    screenX: screenX,
                    screenY: screenY,
                    button: 0,
                    buttons: buttons
                });
            }

            function getTouchDistance(t1, t2) {
                var dx = t2.clientX - t1.clientX;
                var dy = t2.clientY - t1.clientY;
                return Math.sqrt(dx * dx + dy * dy);
            }

            function isMapControl(el) {
                if (!el || typeof el.closest !== 'function') return false;
                return !!el.closest(CONTROL_SELECTOR);
            }

            function findMapViewport(el) {
                if (!el || typeof el.closest !== 'function') return null;
                var viewport = el.closest('.olMapViewport');
                if (viewport) return viewport;
                var map = el.closest(MAP_SELECTOR);
                if (!map) return null;
                return map.querySelector('.olMapViewport') || map;
            }

            function installIntoDocument(doc, win) {
                try {
                    if (!doc || !win || win.__fleethubMapTouchInstalled) return;
                    win.__fleethubMapTouchInstalled = true;
                    injectCss(doc);

                    var state = {
                        activeMap: null,
                        dragging: false,
                        mouseDownSent: false,
                        pinching: false,
                        startX: 0,
                        startY: 0,
                        lastX: 0,
                        lastY: 0,
                        lastScreenX: 0,
                        lastScreenY: 0,
                        pinchStartDist: 0,
                        lastZoomAt: 0,
                        lastTapAt: 0,
                        lastTapX: 0,
                        lastTapY: 0
                    };

                    function endDragIfNeeded() {
                        if (state.mouseDownSent && state.activeMap) {
                            try {
                                state.activeMap.dispatchEvent(
                                    makeMouseEvent(
                                        win,
                                        'mouseup',
                                        state.lastX,
                                        state.lastY,
                                        state.lastScreenX,
                                        state.lastScreenY,
                                        0
                                    )
                                );
                            } catch (e) {}
                        }
                        state.mouseDownSent = false;
                        state.dragging = false;
                    }

                    doc.addEventListener('touchstart', function(e) {
                        var target = e.target;
                        if (isMapControl(target)) return;
                        var mapEl = findMapViewport(target);
                        if (!mapEl) return;

                        if (e.touches.length === 2) {
                            endDragIfNeeded();
                            state.activeMap = mapEl;
                            state.pinching = true;
                            state.pinchStartDist = getTouchDistance(e.touches[0], e.touches[1]);
                            e.preventDefault();
                            e.stopPropagation();
                            return;
                        }

                        if (e.touches.length === 1) {
                            var t = e.touches[0];
                            state.activeMap = mapEl;
                            state.pinching = false;
                            state.dragging = false;
                            state.mouseDownSent = false;
                            state.startX = t.clientX;
                            state.startY = t.clientY;
                            state.lastX = t.clientX;
                            state.lastY = t.clientY;
                            state.lastScreenX = t.screenX;
                            state.lastScreenY = t.screenY;
                        }
                    }, { passive: false, capture: true });

                    doc.addEventListener('touchmove', function(e) {
                        if (!state.activeMap) return;

                        if (e.touches.length === 2) {
                            if (!state.pinching) {
                                endDragIfNeeded();
                                state.pinching = true;
                                state.pinchStartDist = getTouchDistance(e.touches[0], e.touches[1]);
                            }
                            e.preventDefault();
                            e.stopPropagation();

                            var dist = getTouchDistance(e.touches[0], e.touches[1]);
                            if (state.pinchStartDist < 10) {
                                state.pinchStartDist = dist;
                                return;
                            }
                            var ratio = dist / state.pinchStartDist;
                            var now = Date.now();
                            if ((ratio > 1.18 || ratio < 0.85) && (now - state.lastZoomAt) > 260) {
                                var cx = (e.touches[0].clientX + e.touches[1].clientX) / 2;
                                var cy = (e.touches[0].clientY + e.touches[1].clientY) / 2;
                                triggerMapZoom(win, state.activeMap, ratio > 1.18, cx, cy);
                                state.pinchStartDist = dist;
                                state.lastZoomAt = now;
                            }
                            return;
                        }

                        if (e.touches.length === 1 && !state.pinching) {
                            var t = e.touches[0];
                            var dx = t.clientX - state.startX;
                            var dy = t.clientY - state.startY;
                            if (!state.dragging && (Math.abs(dx) > 6 || Math.abs(dy) > 6)) {
                                state.dragging = true;
                            }
                            if (state.dragging) {
                                e.preventDefault();
                                e.stopPropagation();
                                if (!state.mouseDownSent) {
                                    state.mouseDownSent = true;
                                    state.activeMap.dispatchEvent(
                                        makeMouseEvent(
                                            win,
                                            'mousedown',
                                            state.startX,
                                            state.startY,
                                            t.screenX - dx,
                                            t.screenY - dy,
                                            1
                                        )
                                    );
                                }
                                state.lastX = t.clientX;
                                state.lastY = t.clientY;
                                state.lastScreenX = t.screenX;
                                state.lastScreenY = t.screenY;
                                state.activeMap.dispatchEvent(
                                    makeMouseEvent(
                                        win,
                                        'mousemove',
                                        t.clientX,
                                        t.clientY,
                                        t.screenX,
                                        t.screenY,
                                        1
                                    )
                                );
                            }
                        }
                    }, { passive: false, capture: true });

                    doc.addEventListener('touchend', function(e) {
                        if (!state.activeMap) return;

                        if (state.pinching) {
                            if (e.touches.length === 0) {
                                state.pinching = false;
                                state.activeMap = null;
                            } else if (e.touches.length === 1) {
                                // Smooth transition when lifting one finger after pinch
                                state.pinching = false;
                                state.pinchStartDist = 0;
                                state.startX = e.touches[0].clientX;
                                state.startY = e.touches[0].clientY;
                            }
                            e.preventDefault();
                            return;
                        }

                        if (state.dragging) {
                            e.preventDefault();
                            e.stopPropagation();
                            endDragIfNeeded();
                            state.activeMap = null;
                            return;
                        }

                        // Quick tap: allow marker clicks through, and support double-tap zoom
                        var now = Date.now();
                        var dt = now - state.lastTapAt;
                        var tapDist = Math.sqrt(
                            Math.pow(state.lastX - state.lastTapX, 2) +
                            Math.pow(state.lastY - state.lastTapY, 2)
                        );
                        if (dt > 0 && dt < 300 && tapDist < 24) {
                            triggerMapZoom(win, state.activeMap, true, state.lastX, state.lastY);
                            state.lastTapAt = 0;
                        } else {
                            state.lastTapAt = now;
                            state.lastTapX = state.lastX;
                            state.lastTapY = state.lastY;
                        }
                        state.activeMap = null;
                    }, { passive: false, capture: true });

                    doc.addEventListener('touchcancel', function() {
                        endDragIfNeeded();
                        state.pinching = false;
                        state.activeMap = null;
                    }, { passive: true, capture: true });

                    // Also install into any same-origin iframes (some legacy GTWeb pages wrap maps in iframes)
                    var iframes = doc.querySelectorAll('iframe');
                    for (var i = 0; i < iframes.length; i++) {
                        (function(frame) {
                            try {
                                if (frame.contentDocument && frame.contentWindow) {
                                    installIntoDocument(frame.contentDocument, frame.contentWindow);
                                }
                            } catch (e) {}
                            frame.addEventListener('load', function() {
                                try {
                                    if (frame.contentDocument && frame.contentWindow) {
                                        installIntoDocument(frame.contentDocument, frame.contentWindow);
                                    }
                                } catch (e) {}
                            });
                        })(iframes[i]);
                    }
                } catch (e) {}
            }

            installIntoDocument(document, window);
        })();
    """.trimIndent()
}
