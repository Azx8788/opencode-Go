package io.github.eslamasabry.oc.engine.integrations.catalog.provideradv

/** Kind of a built-in provider template. */
public enum class ProviderTemplateKind {
    /** Direct provider endpoint (first-party API). */
    Direct,

    /** Gateway/aggregator endpoint. */
    Gateway,
}

/** One built-in provider template (ported from legacy `builtin_provider_templates.dart`, minus retired entries). */
public data class ProviderTemplate(
    /** Stable template id. */
    public val id: String,
    /** Display name. */
    public val name: String,
    /** Base URL (https only). */
    public val baseUrl: String,
    /** Wire protocol spoken at [baseUrl]. */
    public val protocol: ProviderWireProtocol,
    /** Template kind. */
    public val kind: ProviderTemplateKind,
    /** Default headers; always empty here so no template ships a hard-coded key. */
    public val defaultHeaders: Map<String, String> = emptyMap(),
)

/**
 * The built-in provider template catalog. TokenRouter is present with its official OpenAI Chat Completions endpoint
 * (`https://api.tokenrouter.com/v1`); retired templates (AiHubMix, Vercel, 302.AI) are deliberately absent.
 */
public object BuiltinProviderTemplates {
    private val C = ProviderWireProtocol.ChatCompletions
    private val G = ProviderWireProtocol.Google
    private val A = ProviderWireProtocol.Anthropic
    private val D = ProviderTemplateKind.Direct
    private val W = ProviderTemplateKind.Gateway

    /** Every shipped template in display order. */
    public val all: List<ProviderTemplate> =
        listOf(
            tpl("openai", "OpenAI", "https://api.openai.com/v1", C, D),
            tpl("gemini", "Gemini", "https://generativelanguage.googleapis.com/v1beta", G, D),
            tpl("apimart", "APIMart", "https://api.apimart.ai/v1", C, W),
            tpl("siliconflow", "硅基流动", "https://api.siliconflow.cn/v1", C, W),
            tpl("modelscope", "魔搭 ModelScope", "https://api-inference.modelscope.cn/v1", C, W),
            tpl("deepseek", "DeepSeek", "https://api.deepseek.com/v1", C, D),
            tpl("moonshot", "月之暗面", "https://api.moonshot.cn/v1", C, D),
            tpl("openrouter", "OpenRouter", "https://openrouter.ai/api/v1", C, W),
            tpl("agentrouter", "AgentRouter", "https://agentrouter.org/v1", C, W),
            tpl("tokenrouter", "TokenRouter", "https://api.tokenrouter.com/v1", C, W),
            tpl("dashscope", "阿里云百炼", "https://dashscope.aliyuncs.com/compatible-mode/v1", C, W),
            tpl("volcengine", "火山引擎", "https://ark.cn-beijing.volces.com/api/v3", C, W),
            tpl("zhipu", "智谱AI开放平台", "https://open.bigmodel.cn/api/paas/v4", C, W),
            tpl("intern", "书生·端砚", "https://discovery-api.intern-ai.org.cn/v1", C, W),
            tpl("stepfun", "阶跃星辰", "https://api.stepfun.com/v1", C, D),
            tpl("hunyuan", "腾讯混元", "https://tokenhub.tencentmaas.com/v1", C, D),
            tpl("xai", "xAI", "https://api.x.ai/v1", C, D),
            tpl("minimax", "MiniMax", "https://api.minimaxi.com/anthropic/v1", A, D),
            tpl("mimo", "MIMO", "https://api.xiaomimimo.com/v1", C, D),
        )

    /** Returns the template with [id], or null when unknown. */
    public fun byId(id: String): ProviderTemplate? = all.firstOrNull { it.id == id }

    private fun tpl(
        id: String,
        name: String,
        baseUrl: String,
        protocol: ProviderWireProtocol,
        kind: ProviderTemplateKind,
    ): ProviderTemplate = ProviderTemplate(id, name, baseUrl, protocol, kind)
}
