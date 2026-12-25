/**
 * محرك الحقن لتطبيق «ذاكرتي»
 * يعترض طلبات الشبكة الصادرة عبر window.fetch و XMLHttpRequest
 * ويضيف رسالة نظام (التعليمات + الذاكرات المرتبطة) قبل إرسال المحادثة إلى chat.deepseek.com.
 * يصمد أمام التنقل الداخلي في تطبيقات الصفحة الواحدة (SPA) عبر history.pushState و MutationObserver.
 */
(function () {
    'use strict';

    // منع التثبيت المكرر عند إعادة تحميل السكربت
    if (window.__DHAKIRATI_INSTALLED__) {
        if (typeof window.__DHAKIRATI__.refreshFromBridge === 'function') {
            window.__DHAKIRATI__.refreshFromBridge();
        }
        return;
    }
    window.__DHAKIRATI_INSTALLED__ = true;

    // علامة داخلية لمنع حقن السياق مرتين في نفس الطلب
    var MARKER_START = '【سياق ذاكرتي — تعليمات دائمة】';
    var MARKER_END = '【نهاية سياق ذاكرتي】';

    // الحالة الافتراضية للإعدادات القادمة من كوتلن
    var state = {
        memoryEnabled: true,
        autoInject: true,
        injectOnlyFirstTurn: false,
        instructions: '',
        projectName: '',
        projectInstructions: '',
        personaName: '',
        personaInstructions: '',
        memories: [],
        lastInjection: null,
        injectionCount: 0,
        lastUrl: location.href
    };

    // قراءة الإعدادات المتزامنة من جسر أندرويد إن وُجد
    function loadConfigFromBridge() {
        try {
            if (window.DhakiratiBridge && typeof window.DhakiratiBridge.getConfigJson === 'function') {
                var raw = window.DhakiratiBridge.getConfigJson();
                if (raw) {
                    applyConfig(JSON.parse(raw));
                }
            }
        } catch (err) {
            // تجاهل أخطاء القراءة الأولية حتى لا تتعطل الصفحة
        }
    }

    // تحديث الإعدادات القادمة من التطبيق
    function applyConfig(cfg) {
        if (!cfg || typeof cfg !== 'object') return;
        state.memoryEnabled = cfg.memoryEnabled !== false;
        state.autoInject = cfg.autoInject !== false;
        state.injectOnlyFirstTurn = cfg.injectOnlyFirstTurn === true;
        state.instructions = typeof cfg.instructions === 'string' ? cfg.instructions.trim() : '';
        state.projectName = typeof cfg.projectName === 'string' ? cfg.projectName.trim() : '';
        state.projectInstructions = typeof cfg.projectInstructions === 'string' ? cfg.projectInstructions.trim() : '';
        state.personaName = typeof cfg.personaName === 'string' ? cfg.personaName.trim() : '';
        state.personaInstructions = typeof cfg.personaInstructions === 'string' ? cfg.personaInstructions.trim() : '';
        state.memories = Array.isArray(cfg.memories) ? cfg.memories : [];
    }

    // تحديد ما إذا كان الرابط هو طلب إرسال رسالة محادثة فعلية
    function isChatCompletionRequest(url, method) {
        var upperMethod = (method || 'GET').toUpperCase();
        if (upperMethod !== 'POST') return false;
        if (!url) return false;

        var u = String(url).toLowerCase();

        // استثناء طلبات المصادقة والتحدي والقوائم والإعدادات
        if (
            u.indexOf('create_pow_challenge') !== -1 ||
            u.indexOf('/auth/') !== -1 ||
            u.indexOf('/users/') !== -1 ||
            u.indexOf('/login') !== -1 ||
            u.indexOf('/logout') !== -1 ||
            u.indexOf('/history') !== -1 ||
            u.indexOf('/delete') !== -1 ||
            u.indexOf('/rename') !== -1 ||
            u.indexOf('/feedback') !== -1 ||
            u.indexOf('/settings') !== -1 ||
            u.indexOf('/upload') !== -1 ||
            u.indexOf('stop_stream') !== -1
        ) {
            return false;
        }

        // مطابقة نقاط إرسال المحادثة المعروفة في DeepSeek وواجهات Chat القياسية
        return (
            u.indexOf('/chat/completion') !== -1 ||
            u.indexOf('/chat/completions') !== -1 ||
            u.indexOf('/api/v0/chat/completion') !== -1 ||
            u.indexOf('/chat/message') !== -1 ||
            u.indexOf('/chat/send') !== -1 ||
            u.indexOf('/conversation') !== -1
        );
    }

    // استخراج كلمات مفتاحية بسيطة لترتيب الذاكرات حسب صلتها برسالة المستخدم
    function tokenize(text) {
        if (!text || typeof text !== 'string') return [];
        return text
            .toLowerCase()
            .replace(/[^\u0600-\u06FFa-z0-9\s]/gi, ' ')
            .split(/\s+/)
            .filter(function (w) { return w.length >= 2; });
    }

    // اختيار الذاكرات المفعّلة وترتيبها وفق الصلة مع نص الرسالة
    function selectRelevantMemories(userText) {
        if (!state.memoryEnabled || !Array.isArray(state.memories) || state.memories.length === 0) {
            return [];
        }

        var enabled = state.memories.filter(function (m) {
            return m && m.enabled !== false && typeof m.text === 'string' && m.text.trim().length > 0;
        });
        if (enabled.length === 0) return [];

        var queryTokens = tokenize(userText);
        var scored = enabled.map(function (m, idx) {
            var score = 0;
            var haystack = ((m.text || '') + ' ' + (m.tags || '')).toLowerCase();
            if (queryTokens.length > 0) {
                for (var i = 0; i < queryTokens.length; i++) {
                    if (haystack.indexOf(queryTokens[i]) !== -1) {
                        score += 2;
                    }
                }
            }
            // إعطاء أفضلية طفيفة للذاكرات المرتبطة بالمشروع النشط
            if (m.projectLinked === true) {
                score += 1;
            }
            return { mem: m, score: score, idx: idx };
        });

        scored.sort(function (a, b) {
            if (b.score !== a.score) return b.score - a.score;
            return a.idx - b.idx;
        });

        // حد أقصى منطقي لتجنب تضخم الطلب (حتى 20 ذاكرة أو 3000 حرف)
        var picked = [];
        var totalChars = 0;
        for (var j = 0; j < scored.length && picked.length < 20; j++) {
            var text = scored[j].mem.text.trim();
            if (totalChars + text.length > 3000 && picked.length > 0) break;
            picked.push(scored[j].mem);
            totalChars += text.length;
        }
        return picked;
    }

    // بناء كتلة السياق (التعليمات + الشخصية + المشروع + الذاكرات)
    function buildSystemBlock(userText) {
        if (!state.autoInject) return { block: '', memoryCount: 0 };

        var parts = [];

        if (state.personaInstructions) {
            var pTitle = state.personaName ? ('الشخصية النشطة (' + state.personaName + '):') : 'الشخصية النشطة:';
            parts.push(pTitle + '\n' + state.personaInstructions);
        }

        if (state.instructions) {
            parts.push('تعليمات دائمة:\n' + state.instructions);
        }

        if (state.projectInstructions) {
            var prTitle = state.projectName ? ('تعليمات المشروع (' + state.projectName + '):') : 'تعليمات المشروع:';
            parts.push(prTitle + '\n' + state.projectInstructions);
        }

        var selectedMemories = selectRelevantMemories(userText);
        if (selectedMemories.length > 0) {
            var lines = selectedMemories.map(function (m) {
                var tagSuffix = (m.tags && m.tags.trim()) ? (' [الوسوم: ' + m.tags.trim() + ']') : '';
                return '- ' + m.text.trim() + tagSuffix;
            });
            parts.push('ذاكرة المستخدم:\n' + lines.join('\n'));
        }

        if (parts.length === 0) {
            return { block: '', memoryCount: 0 };
        }

        var block =
            MARKER_START + '\n' +
            'اعتمد المعلومات والتعليمات التالية في إجاباتك دون الإشارة إلى أنها مُدرجة تلقائياً:\n\n' +
            parts.join('\n\n') + '\n' +
            MARKER_END;

        return { block: block, memoryCount: selectedMemories.length };
    }

    // إبلاغ تطبيق أندرويد بنجاح الحقن لعرض الحالة للمستخدم
    function reportInjection(url, memoryCount, previewText, payloadType) {
        state.injectionCount += 1;
        var info = {
            timestamp: Date.now(),
            url: String(url || ''),
            memoryCount: memoryCount,
            hasInstructions: state.instructions.length > 0,
            projectName: state.projectName,
            personaName: state.personaName,
            payloadType: payloadType,
            preview: String(previewText || '').slice(0, 600),
            count: state.injectionCount
        };
        state.lastInjection = info;

        try {
            if (window.DhakiratiBridge && typeof window.DhakiratiBridge.onInjectionEvent === 'function') {
                window.DhakiratiBridge.onInjectionEvent(JSON.stringify(info));
            }
        } catch (err) {
            // عدم تعطيل الطلب في حال تعذر الإبلاغ
        }
    }

    // تعديل جسم طلب JSON لإضافة رسالة النظام قبل رسالة المستخدم
    function injectIntoJsonBody(rawBody, url) {
        if (typeof rawBody !== 'string' || !rawBody) return rawBody;
        if (rawBody.indexOf(MARKER_START) !== -1) return rawBody;

        var parsed;
        try {
            parsed = JSON.parse(rawBody);
        } catch (err) {
            return rawBody;
        }
        if (!parsed || typeof parsed !== 'object') return rawBody;

        // عند تفعيل خيار "أول رسالة فقط"، نتحقق من وجود parent_message_id
        if (state.injectOnlyFirstTurn && parsed.parent_message_id !== null && parsed.parent_message_id !== undefined) {
            return rawBody;
        }

        // الحالة 1: صيغة DeepSeek Web ({ prompt: "...", parent_message_id: ..., chat_session_id: ... })
        if (typeof parsed.prompt === 'string' && parsed.prompt.trim().length > 0) {
            if (parsed.prompt.indexOf(MARKER_START) !== -1) return rawBody;
            var resPrompt = buildSystemBlock(parsed.prompt);
            if (!resPrompt.block) return rawBody;
            parsed.prompt = resPrompt.block + '\n\n' + parsed.prompt;
            reportInjection(url, resPrompt.memoryCount, resPrompt.block, 'prompt');
            return JSON.stringify(parsed);
        }

        // الحالة 2: صيغة OpenAI / messages array ({ messages: [...] })
        if (Array.isArray(parsed.messages) && parsed.messages.length > 0) {
            var lastUserMsg = '';
            for (var i = parsed.messages.length - 1; i >= 0; i--) {
                var item = parsed.messages[i];
                if (item && item.role === 'user' && typeof item.content === 'string') {
                    lastUserMsg = item.content;
                    break;
                }
            }
            var resMsgs = buildSystemBlock(lastUserMsg);
            if (!resMsgs.block) return rawBody;

            if (parsed.messages[0] && parsed.messages[0].role === 'system' && typeof parsed.messages[0].content === 'string') {
                if (parsed.messages[0].content.indexOf(MARKER_START) === -1) {
                    parsed.messages[0].content = resMsgs.block + '\n\n' + parsed.messages[0].content;
                }
            } else {
                parsed.messages.unshift({ role: 'system', content: resMsgs.block });
            }
            reportInjection(url, resMsgs.memoryCount, resMsgs.block, 'messages');
            return JSON.stringify(parsed);
        }

        // الحالة 3: صيغ بديلة مثل { message: "..." } أو { input: "..." }
        var altKeys = ['message', 'input', 'text', 'query'];
        for (var k = 0; k < altKeys.length; k++) {
            var key = altKeys[k];
            if (typeof parsed[key] === 'string' && parsed[key].trim().length > 0) {
                if (parsed[key].indexOf(MARKER_START) !== -1) return rawBody;
                var resAlt = buildSystemBlock(parsed[key]);
                if (!resAlt.block) return rawBody;
                parsed[key] = resAlt.block + '\n\n' + parsed[key];
                reportInjection(url, resAlt.memoryCount, resAlt.block, key);
                return JSON.stringify(parsed);
            }
        }

        return rawBody;
    }

    // اعتراض window.fetch مع حفظ النسخة الأصلية
    function installFetchHook() {
        if (typeof window.fetch !== 'function') return;
        if (window.fetch.__dhakiratiWrapped__) return;

        var originalFetch = window.fetch;
        var wrappedFetch = function (input, init) {
            try {
                var url = (typeof input === 'string')
                    ? input
                    : (input && typeof input.url === 'string' ? input.url : String(input));
                var method = (init && init.method)
                    ? init.method
                    : (input && input.method ? input.method : 'GET');

                if (isChatCompletionRequest(url, method)) {
                    // حالة تمرير الجسم في init.body كنص JSON
                    if (init && typeof init.body === 'string') {
                        var modifiedBody = injectIntoJsonBody(init.body, url);
                        if (modifiedBody !== init.body) {
                            var newInit = Object.assign({}, init, { body: modifiedBody });
                            if (newInit.headers) {
                                try {
                                    var h = new Headers(newInit.headers);
                                    h.delete('content-length');
                                    newInit.headers = h;
                                } catch (e) {}
                            }
                            return originalFetch.call(this, input, newInit);
                        }
                    } else if (input instanceof Request && (!init || !init.body)) {
                        // حالة تمرير كائن Request مباشر
                        var clonedReq = input.clone();
                        return clonedReq.text().then(function (bodyText) {
                            var modified = injectIntoJsonBody(bodyText, url);
                            if (modified === bodyText) {
                                return originalFetch.call(window, input, init);
                            }
                            var headers = new Headers(input.headers);
                            headers.delete('content-length');
                            var updatedReq = new Request(input.url, {
                                method: input.method,
                                headers: headers,
                                body: modified,
                                mode: input.mode,
                                credentials: input.credentials,
                                cache: input.cache,
                                redirect: input.redirect,
                                referrer: input.referrer,
                                referrerPolicy: input.referrerPolicy,
                                integrity: input.integrity
                            });
                            return originalFetch.call(window, updatedReq);
                        }).catch(function () {
                            return originalFetch.call(window, input, init);
                        });
                    }
                }
            } catch (err) {
                // متابعة الطلب الأصلي في أي حالة خطأ غير متوقعة
            }
            return originalFetch.apply(this, arguments);
        };

        wrappedFetch.__dhakiratiWrapped__ = true;
        window.fetch = wrappedFetch;
    }

    // اعتراض XMLHttpRequest (open + send)
    function installXhrHook() {
        if (typeof window.XMLHttpRequest !== 'function') return;
        var proto = window.XMLHttpRequest.prototype;
        if (proto.send.__dhakiratiWrapped__) return;

        var originalOpen = proto.open;
        var originalSend = proto.send;

        proto.open = function (method, url) {
            this.__dhakiratiMethod = method;
            this.__dhakiratiUrl = url;
            return originalOpen.apply(this, arguments);
        };

        var wrappedSend = function (body) {
            try {
                if (typeof body === 'string' && isChatCompletionRequest(this.__dhakiratiUrl, this.__dhakiratiMethod)) {
                    var modified = injectIntoJsonBody(body, this.__dhakiratiUrl);
                    return originalSend.call(this, modified);
                }
            } catch (err) {
                // عدم تعطيل الطلب الأصلي
            }
            return originalSend.apply(this, arguments);
        };

        wrappedSend.__dhakiratiWrapped__ = true;
        proto.send = wrappedSend;
    }

    // ضمان بقاء الخطافات بعد التنقل الداخلي (SPA)
    function ensureHooksAlive() {
        installFetchHook();
        installXhrHook();
        if (location.href !== state.lastUrl) {
            state.lastUrl = location.href;
            loadConfigFromBridge();
        }
    }

    // اعتراض history.pushState و history.replaceState و popstate
    function installSpaHooks() {
        var wrapHistory = function (fnName) {
            var original = history[fnName];
            if (typeof original !== 'function' || original.__dhakiratiWrapped__) return;
            var wrapped = function () {
                var result = original.apply(this, arguments);
                ensureHooksAlive();
                return result;
            };
            wrapped.__dhakiratiWrapped__ = true;
            history[fnName] = wrapped;
        };

        wrapHistory('pushState');
        wrapHistory('replaceState');
        window.addEventListener('popstate', ensureHooksAlive, true);
    }

    // مراقب DOM لإعادة التحقق من الخطافات عند تحديث واجهة الصفحة الواحدة
    function installMutationObserver() {
        if (typeof MutationObserver !== 'function') return;
        var timer = null;
        var observer = new MutationObserver(function () {
            if (timer) return;
            timer = setTimeout(function () {
                timer = null;
                ensureHooksAlive();
            }, 600);
        });

        var target = document.documentElement || document.body;
        if (target) {
            observer.observe(target, { childList: true, subtree: true });
        } else {
            document.addEventListener('DOMContentLoaded', function () {
                if (document.documentElement) {
                    observer.observe(document.documentElement, { childList: true, subtree: true });
                }
            });
        }
    }

    // واجهة عامة للتواصل مع كوتلن وللتحقق اليدوي
    window.__DHAKIRATI__ = {
        updateConfig: function (jsonOrObj) {
            try {
                var cfg = (typeof jsonOrObj === 'string') ? JSON.parse(jsonOrObj) : jsonOrObj;
                applyConfig(cfg);
            } catch (err) {}
        },
        refreshFromBridge: loadConfigFromBridge,
        getState: function () {
            return {
                memoryEnabled: state.memoryEnabled,
                autoInject: state.autoInject,
                injectOnlyFirstTurn: state.injectOnlyFirstTurn,
                instructionsLength: state.instructions.length,
                memoriesCount: state.memories.length,
                projectName: state.projectName,
                personaName: state.personaName,
                injectionCount: state.injectionCount
            };
        },
        getLastInjection: function () {
            return state.lastInjection;
        },
        previewBlock: function (sampleText) {
            return buildSystemBlock(sampleText || '');
        }
    };

    // بدء التفعيل بالترتيب
    loadConfigFromBridge();
    installFetchHook();
    installXhrHook();
    installSpaHooks();
    installMutationObserver();
})();
