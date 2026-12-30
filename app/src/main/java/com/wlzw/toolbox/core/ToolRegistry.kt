package com.wlzw.toolbox.core

/** 工具注册表：只负责持有与查询，不做任何 UI/业务判断。 */
class ToolRegistry {

    private val specs = LinkedHashMap<String, ToolSpec>()

    fun register(spec: ToolSpec) {
        require(spec.id.isNotBlank()) { "tool id 不能为空" }
        require(!specs.containsKey(spec.id)) { "tool id 重复注册: ${spec.id}" }
        specs[spec.id] = spec
    }

    fun find(id: String?): ToolSpec? = id?.let { specs[it] }

    fun all(): List<ToolSpec> = specs.values.toList()

    fun byCategory(category: ToolCategory?): List<ToolSpec> =
        if (category == null) all() else specs.values.filter { it.category == category }

    fun search(query: String, category: ToolCategory? = null): List<ToolSpec> =
        byCategory(category).filter { it.matches(query) }

    /** 首页分组：按分类枚举顺序返回，空分类自动忽略。 */
    fun grouped(category: ToolCategory? = null, query: String = ""): List<Pair<ToolCategory, List<ToolSpec>>> =
        ToolCategory.entries
            .map { it to search(query, it) }
            .filter { it.second.isNotEmpty() }
            .let { if (category == null) it else it.filter { pair -> pair.first == category } }
}
