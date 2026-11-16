package com.emptor.engine.analyze

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

/**
 * 够用的 JSON Schema 子集校验器（不引第三方依赖）。
 *
 * 支持 `contracts/schemas` 下各份 schema 里实际用到的关键字：
 * `type`（含联合）、`const`、`enum`、`pattern`、`minLength` / `maxLength`、
 * `minimum` / `maximum`、`required`、`properties`、`additionalProperties=false`、
 * `items`、`minItems` / `maxItems`、`anyOf`、`allOf`、`if / then / else`、`$ref`（只认 `#/$defs/...`）。
 *
 * 没写的关键字（`format`、`uniqueItems`、`patternProperties` 等）**不校验也不报错**——
 * 判断口径是「宁可漏检，不许误判」，漏掉的由 `tools/check_contracts.py` 在仓库侧补。
 *
 * 返回空列表＝通过；否则每条是「路径 + 原因」，最多给调用方看前三条。
 */
object SchemaValidator {

    fun validate(json: String, schema: String): List<String> {
        val value = try {
            JSONTokener(json).nextValue()
        } catch (broken: Exception) {
            return listOf("$ 不是合法 JSON：${broken.message}")
        }
        val root = try {
            JSONObject(schema)
        } catch (broken: Exception) {
            return listOf("schema 自身不是合法 JSON：${broken.message}")
        }
        val errors = ArrayList<String>()
        check(value, root, "$", root, errors)
        return errors
    }

    // ---- 递归 ----

    private fun check(value: Any?, schema: JSONObject, path: String, root: JSONObject, errors: MutableList<String>) {
        if (errors.size >= MAX_ERRORS) return

        refOf(schema)?.let { ref ->
            val target = resolve(ref, root)
            if (target == null) {
                errors += "$path：schema 里找不到 \$ref $ref"
            } else {
                check(value, target, path, root, errors)
            }
            return
        }

        schema.optJSONArray("allOf")?.let { all ->
            for (i in 0 until all.length()) {
                check(value, all.getJSONObject(i), path, root, errors)
            }
        }

        schema.optJSONArray("anyOf")?.let { any ->
            val branchErrors = ArrayList<List<String>>()
            var passed = false
            for (i in 0 until any.length()) {
                val local = ArrayList<String>()
                check(value, any.getJSONObject(i), path, root, local)
                if (local.isEmpty()) {
                    passed = true
                    break
                }
                branchErrors += local
            }
            if (!passed) {
                val first = branchErrors.firstOrNull()?.firstOrNull() ?: "没有匹配的分支"
                errors += "$path：不满足 anyOf（$first）"
            }
        }

        // if / then / else：if 只用来分流，它自己的报错不外露
        schema.optJSONObject("if")?.let { condition ->
            val local = ArrayList<String>()
            check(value, condition, path, root, local)
            val branch = if (local.isEmpty()) schema.optJSONObject("then") else schema.optJSONObject("else")
            branch?.let { check(value, it, path, root, errors) }
        }

        typeOf(schema)?.let { expected ->
            if (!matchesType(value, expected)) {
                errors += "$path：类型应为 $expected，实际是 ${actualType(value)}"
                return // 类型都不对，后面的约束没有意义
            }
        }

        if (schema.has("const") && !deepEquals(value, schema.get("const"))) {
            errors += "$path：应为常量 ${schema.get("const")}"
        }

        schema.optJSONArray("enum")?.let { allowed ->
            if (!contains(allowed, value)) {
                errors += "$path：不在枚举 ${allowed.join("|")} 内（实际 ${render(value)}）"
            }
        }

        when (value) {
            is String -> checkString(value, schema, path, errors)
            is Number -> checkNumber(value, schema, path, errors)
            is JSONObject -> checkObject(value, schema, path, root, errors)
            is JSONArray -> checkArray(value, schema, path, root, errors)
        }
    }

    private fun checkString(value: String, schema: JSONObject, path: String, errors: MutableList<String>) {
        schema.optString("pattern").takeIf { it.isNotEmpty() }?.let { pattern ->
            val ok = try {
                Regex(pattern).containsMatchIn(value)
            } catch (bad: Exception) {
                true // schema 自己写错了不算数据的问题
            }
            if (!ok) errors += "$path：不匹配 $pattern（实际 ${render(value)}）"
        }
        if (schema.has("minLength") && value.length < schema.optInt("minLength")) {
            errors += "$path：长度应 ≥ ${schema.optInt("minLength")}，实际 ${value.length}"
        }
        if (schema.has("maxLength") && value.length > schema.optInt("maxLength")) {
            errors += "$path：长度应 ≤ ${schema.optInt("maxLength")}，实际 ${value.length}"
        }
    }

    private fun checkNumber(value: Number, schema: JSONObject, path: String, errors: MutableList<String>) {
        val number = value.toDouble()
        if (schema.has("minimum") && number < schema.optDouble("minimum")) {
            errors += "$path：应 ≥ ${schema.optDouble("minimum")}，实际 $number"
        }
        if (schema.has("maximum") && number > schema.optDouble("maximum")) {
            errors += "$path：应 ≤ ${schema.optDouble("maximum")}，实际 $number"
        }
        if (schema.optString("type") == "integer" && number % 1.0 != 0.0) {
            errors += "$path：应为整数，实际 $number"
        }
    }

    private fun checkObject(
        value: JSONObject,
        schema: JSONObject,
        path: String,
        root: JSONObject,
        errors: MutableList<String>,
    ) {
        schema.optJSONArray("required")?.let { required ->
            for (i in 0 until required.length()) {
                val name = required.getString(i)
                if (!value.has(name)) errors += "$path：缺必填字段 $name"
            }
        }
        val properties = schema.optJSONObject("properties")
        if (properties != null) {
            val names = properties.keys()
            while (names.hasNext()) {
                val key = names.next()
                if (value.has(key)) {
                    check(value.get(key), properties.getJSONObject(key), "$path.$key", root, errors)
                }
            }
        }
        val additional = schema.opt("additionalProperties")
        if (additional is Boolean && !additional) {
            val names = value.keys()
            while (names.hasNext()) {
                val key = names.next()
                if (properties == null || !properties.has(key)) {
                    errors += "$path：多出字段 $key（additionalProperties=false）"
                }
            }
        }
    }

    private fun checkArray(
        value: JSONArray,
        schema: JSONObject,
        path: String,
        root: JSONObject,
        errors: MutableList<String>,
    ) {
        if (schema.has("minItems") && value.length() < schema.optInt("minItems")) {
            errors += "$path：至少 ${schema.optInt("minItems")} 项，实际 ${value.length()}"
        }
        if (schema.has("maxItems") && value.length() > schema.optInt("maxItems")) {
            errors += "$path：最多 ${schema.optInt("maxItems")} 项，实际 ${value.length()}"
        }
        val items = schema.optJSONObject("items") ?: return
        for (i in 0 until value.length()) {
            check(value.get(i), items, "$path[$i]", root, errors)
        }
    }

    // ---- 小工具 ----

    private const val MAX_ERRORS = 20

    private fun refOf(schema: JSONObject): String? = schema.optString("\$ref").takeIf { it.startsWith("#/") }

    private fun resolve(ref: String, root: JSONObject): JSONObject? {
        var node: JSONObject = root
        ref.removePrefix("#/").split('/').forEach { raw ->
            val key = raw.replace("~1", "/").replace("~0", "~")
            node = node.optJSONObject(key) ?: return null
        }
        return node
    }

    private fun typeOf(schema: JSONObject): List<String>? = when (val raw = schema.opt("type")) {
        null -> null
        is String -> listOf(raw)
        is JSONArray -> (0 until raw.length()).map { raw.getString(it) }
        else -> null
    }

    private fun matchesType(value: Any?, expected: List<String>): Boolean {
        val actual = actualType(value)
        return expected.any { it == actual || (it == "number" && actual == "integer") }
    }

    private fun actualType(value: Any?): String = when (value) {
        null, JSONObject.NULL -> "null"
        is JSONObject -> "object"
        is JSONArray -> "array"
        is String -> "string"
        is Boolean -> "boolean"
        is Int, is Long, is Short, is Byte -> "integer"
        is Number -> "number"
        else -> value.javaClass.simpleName
    }

    private fun deepEquals(left: Any?, right: Any?): Boolean {
        val a = normalize(left)
        val b = normalize(right)
        return when {
            a == null && b == null -> true
            a is Number && b is Number -> a.toDouble() == b.toDouble()
            a is JSONObject && b is JSONObject -> {
                val leftKeys = keysOf(a)
                val rightKeys = keysOf(b)
                if (leftKeys.toSet() != rightKeys.toSet()) return false
                leftKeys.all { key -> deepEquals(a.get(key), b.get(key)) }
            }

            a is JSONArray && b is JSONArray -> {
                if (a.length() != b.length()) return false
                (0 until a.length()).all { i -> deepEquals(a.get(i), b.get(i)) }
            }

            else -> a == b
        }
    }

    /** `JSONObject.keys()` 返回的是 Iterator（Android 与 org.json 都没有 Kotlin 友好的 keySet）。 */
    private fun keysOf(json: JSONObject): List<String> {
        val keys = ArrayList<String>()
        val iterator = json.keys()
        while (iterator.hasNext()) keys += iterator.next()
        return keys
    }

    private fun contains(allowed: JSONArray, value: Any?): Boolean {
        for (i in 0 until allowed.length()) {
            if (deepEquals(allowed.get(i), value)) return true
        }
        return false
    }

    private fun normalize(value: Any?): Any? = if (value === JSONObject.NULL) null else value

    private fun render(value: Any?): String = when (value) {
        null, JSONObject.NULL -> "null"
        is String -> "\"${value.take(40)}\""
        else -> value.toString().take(40)
    }
}