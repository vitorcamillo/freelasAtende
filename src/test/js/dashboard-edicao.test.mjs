import test from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import vm from "node:vm";

function painel() {
    const elements = {};
    const storage = new Map();
    const events = {};
    const streams = [];
    const document = {
        addEventListener() {},
        getElementById: id => elements[id] ??= { classList: { remove() {} } }
    };
    const context = vm.createContext({
        document, clearTimeout() {}, setTimeout() {},
        localStorage: { getItem: key => storage.get(key), setItem: (k, v) => storage.set(k, v) },
        addEventListener(name, fn) { events[name] = fn; },
        EventSource: class {
            constructor(url) { this.url = url; streams.push(this); }
            addEventListener(name, fn) { this[name] = fn; }
            close() { this.closed = true; }
        }
    });
    context.window = context;
    const run = code => vm.runInContext(code, context);
    for (const suffix of ["-utils", "-overview", "-actions", "-inbox-logs", ""]) {
        run(readFileSync(new URL("../../main/resources/static/js/dashboard" + suffix + ".js", import.meta.url), "utf8"));
    }
    return { context, elements, document, events, streams, storage, run };
}

test("polling mantém rascunho, seleção e foco apenas na mesma ação", async () => {
    const { context, elements, document } = painel();
    let action = { id: 1, perguntaParaUsuario: "Dúvida" };
    context.fetchJson = async () => [{ ...action }];
    context.renderPlatformFilter = context.renderActions = () => {};
    context.filteredActions = () => [action];
    const ids = ["teachingContextText", "iaQuestionAnswerText", "iaQuestionRuleText", "actionReasonSelect"];
    let sections, html;
    elements.actionDetail = {
        querySelectorAll: () => sections,
        set innerHTML(value) {
            html = value;
            sections = [{ open: false }, { open: false }];
            document.activeElement = null;
            for (const id of ids) {
                elements[id] = {
                    id, value: id === "actionReasonSelect" ? "BOM_TOM" : "",
                    focus() { document.activeElement = this; },
                    setSelectionRange(start, end) { this.selectionStart = start; this.selectionEnd = end; }
                };
            }
        }
    };
    await context.loadActions();
    const field = elements.teachingContextText;
    const values = ["rascunho", "resposta", "regra", "OUTRO"];
    ids.forEach((id, i) => elements[id].value = values[i]);
    field.focus();
    field.setSelectionRange(2, 4);
    sections[1].open = true;
    await context.loadActions();
    assert.ok(field === elements.teachingContextText);
    action.proximaAcaoSugerida = "Novo estado";
    await context.loadActions();
    assert.match(html, /Novo estado/);
    assert.deepEqual(ids.map(id => elements[id].value), values);
    assert.ok(sections[1].open);
    assert.equal(document.activeElement, elements.teachingContextText);
    assert.equal(document.activeElement.selectionStart, 2);
    assert.equal(document.activeElement.selectionEnd, 4);
    context.postJson = async () => ({});
    context.refreshCore = context.loadActions;
    context.showToast = () => {};
    action.proximaAcaoSugerida = "Depois do envio";
    await context.registrarContextoEnsino(1);
    assert.match(html, /Depois do envio/);
    assert.equal(elements.teachingContextText.value, "");
    assert.equal(elements.iaQuestionAnswerText.value, "resposta");
    action.id++;
    await context.loadActions();
    assert.equal(elements.teachingContextText.value, "");
    assert.equal(elements.actionReasonSelect.value, "BOM_TOM");
});

test("403 paralelo compartilha prompt e reconecta SSE uma vez", async () => {
    const { context, streams, storage, elements } = painel();
    context.connectSSE();
    let prompts = 0;
    context.prompt = () => { prompts++; return "simulado"; };
    elements.modoSistemaSelect = { value: "teste" };
    context.refreshCore = async () => {};
    const calls = [];
    context.fetch = async (_, options) => {
        calls.push(options.method || "GET");
        return { ok: options.headers["X-Control-Token"] === "simulado", status: 403, json: () => ({}) };
    };
    await Promise.all([context.fetchJson("/a"), context.postJson("/b"), context.alterarModoDashboard()]);
    assert.deepEqual(calls.sort(), ["GET", "GET", "POST", "POST", "PUT", "PUT"]);
    assert.equal(prompts, 1);
    assert.ok(storage.has("controleApiToken"));
    assert.equal(streams.length, 2);
    assert.ok(streams[0].closed && streams[1].url.includes("?token="));
});

for (const cancel of [true, false]) {
    test(cancel ? "cancelamento mantém erro" : "segundo 403 encerra repetição", async () => {
        const { context } = painel();
        let calls = 0, prompts = 0;
        context.prompt = () => { prompts++; return cancel ? null : "simulado"; };
        context.fetch = async () => { calls++; return { status: 403 }; };
        await assert.rejects(context.fetchJson("/a"), /403/);
        await assert.rejects(context.fetchJson("/b"), /403/);
        assert.equal(prompts, 1);
        assert.equal(calls, cancel ? 2 : 3);
    });
}

test("falha total, sucesso parcial e erro do operador", async () => {
    const { context, elements, events } = painel();
    context.renderOperationError = context.renderOpsError = () => {};
    context.fetchJson = async () => { throw Error("falha"); };
    await context.refreshCore();
    assert.equal(elements.lastUpdate.textContent, "Falha ao atualizar");
    context.loadModoSistema = async () => {};
    await context.refreshCore();
    assert.match(elements.lastUpdate.textContent, /^Atualizado em/);
    events.unhandledrejection({ reason: Error("erro do operador") });
    assert.equal(elements.toast.textContent, "erro do operador");
});

test("SSE descarta linhas antigas", () => {
    const { elements, streams, run } = painel();
    const rows = [];
    elements.logsContainer = {
        querySelector: () => null,
        insertAdjacentHTML: (_, html) => rows.unshift(html),
        get childElementCount() { return rows.length; },
        lastElementChild: { remove: () => rows.pop() }
    };
    run('state.activeTab = "logs"; connectSSE()');
    for (let i = 1; i <= 502; i++) streams[0].log({ data: JSON.stringify({ mensagem: String(i) }) });
    assert.equal(rows.length, 500);
    assert.match(rows.at(-1), />3<\/p>/);
});
