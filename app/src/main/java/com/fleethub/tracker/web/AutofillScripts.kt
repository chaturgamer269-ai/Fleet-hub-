package com.fleethub.tracker.web

import org.json.JSONObject

/**
 * Generates safe, non-submitting autofill JavaScript for login forms.
 *
 * Strictly only populates username and password fields for the matching portal host.
 * It NEVER clicks Login, NEVER submits forms, and NEVER interacts with
 * Cloudflare Turnstile or any CAPTCHA / anti-bot challenge.
 */
object AutofillScripts {

    fun buildFillScript(username: String, password: String): String {
        val safeUser = JSONObject.quote(username)
        val safePass = JSONObject.quote(password)
        return """
            (function() {
                try {
                    var targetUser = $safeUser;
                    var targetPass = $safePass;

                    function isVisible(el) {
                        if (!el || el.disabled || el.readOnly) return false;
                        var style = window.getComputedStyle(el);
                        if (!style || style.display === 'none' || style.visibility === 'hidden') return false;
                        var rect = el.getBoundingClientRect();
                        return rect.width > 0 && rect.height > 0;
                    }

                    function setNativeValue(el, value) {
                        if (!el) return false;
                        var proto = Object.getPrototypeOf(el);
                        var setter = Object.getOwnPropertyDescriptor(proto, 'value')
                            && Object.getOwnPropertyDescriptor(proto, 'value').set;
                        if (!setter) {
                            setter = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set;
                        }
                        if (setter) {
                            setter.call(el, value);
                        } else {
                            el.value = value;
                        }
                        el.dispatchEvent(new Event('input', { bubbles: true }));
                        el.dispatchEvent(new Event('change', { bubbles: true }));
                        return true;
                    }

                    // 1. GeoTrackers GTWeb exact selectors first
                    var userInput = document.getElementById('j_username')
                        || document.querySelector('input[name="j_username"]');
                    var passInput = document.getElementById('j_password')
                        || document.querySelector('input[name="j_password"]');

                    // 2. Universal fallback for Fleetx and custom tracking portals
                    if (!passInput || !isVisible(passInput)) {
                        var pwCandidates = Array.prototype.slice.call(
                            document.querySelectorAll('input[type="password"]')
                        ).filter(isVisible);
                        if (pwCandidates.length > 0) {
                            passInput = pwCandidates[0];
                        }
                    }

                    if (passInput && (!userInput || !isVisible(userInput))) {
                        var scope = passInput.form || document;
                        var allInputs = Array.prototype.slice.call(
                            scope.querySelectorAll('input')
                        ).filter(function(el) {
                            if (!isVisible(el)) return false;
                            var t = (el.getAttribute('type') || 'text').toLowerCase();
                            return t === 'text' || t === 'email' || t === 'tel' || t === 'number' || t === '';
                        });

                        // Prefer explicit login/user/email/mobile hints
                        var hinted = allInputs.filter(function(el) {
                            var meta = ((el.name || '') + ' ' + (el.id || '') + ' ' +
                                (el.placeholder || '') + ' ' + (el.getAttribute('autocomplete') || '')).toLowerCase();
                            return /user|email|mail|phone|mobile|login|uname|account|uid/.test(meta);
                        });
                        if (hinted.length > 0) {
                            userInput = hinted[0];
                        } else if (allInputs.length > 0) {
                            // Choose the last visible text input that appears before the password field
                            var pwIndex = -1;
                            var formControls = Array.prototype.slice.call(scope.querySelectorAll('input'));
                            pwIndex = formControls.indexOf(passInput);
                            var beforePw = allInputs.filter(function(el) {
                                return formControls.indexOf(el) < pwIndex;
                            });
                            userInput = beforePw.length > 0 ? beforePw[beforePw.length - 1] : allInputs[0];
                        }
                    }

                    var filledUser = false;
                    var filledPass = false;
                    if (userInput && isVisible(userInput) && targetUser) {
                        filledUser = setNativeValue(userInput, targetUser);
                    }
                    if (passInput && isVisible(passInput) && targetPass) {
                        filledPass = setNativeValue(passInput, targetPass);
                    }

                    var hasVerification = !!(
                        document.querySelector('.cf-turnstile') ||
                        document.querySelector('iframe[src*="challenges.cloudflare.com"]') ||
                        document.querySelector('.g-recaptcha') ||
                        document.querySelector('.h-captcha')
                    );

                    return JSON.stringify({
                        hasLoginForm: !!(passInput && isVisible(passInput)),
                        filledUser: filledUser,
                        filledPass: filledPass,
                        hasVerification: hasVerification
                    });
                } catch (e) {
                    return JSON.stringify({
                        hasLoginForm: false,
                        filledUser: false,
                        filledPass: false,
                        hasVerification: false
                    });
                }
            })();
        """.trimIndent()
    }

    /** Passive check to see whether the currently loaded page displays a login form. */
    val detectLoginPageScript: String = """
        (function() {
            try {
                function isVisible(el) {
                    if (!el || el.disabled) return false;
                    var style = window.getComputedStyle(el);
                    if (!style || style.display === 'none' || style.visibility === 'hidden') return false;
                    var rect = el.getBoundingClientRect();
                    return rect.width > 0 && rect.height > 0;
                }
                var pwCandidates = Array.prototype.slice.call(
                    document.querySelectorAll('input[type="password"]')
                ).filter(isVisible);
                var hasVerification = !!(
                    document.querySelector('.cf-turnstile') ||
                    document.querySelector('iframe[src*="challenges.cloudflare.com"]') ||
                    document.querySelector('.g-recaptcha') ||
                    document.querySelector('.h-captcha')
                );
                return JSON.stringify({
                    hasLoginForm: pwCandidates.length > 0,
                    hasVerification: hasVerification
                });
            } catch (e) {
                return JSON.stringify({ hasLoginForm: false, hasVerification: false });
            }
        })();
    """.trimIndent()
}
