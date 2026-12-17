package app.hushmessenger.patches.controls

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference

/**
 * Liquid Glass tab bar (#280): the bottom tab bar gets iOS-style Liquid Glass — a blur of what's
 * behind it, edge highlights along its top rim, and an adjustable tint over everything. The tint
 * is saved under [TINT_LEVEL] and picked up by the extension's [LiquidGlassTabBar.color] and
 * [LiquidGlassTabBar.pill]. On by default; turn it off in HushMessenger settings > Controls.
 *
 * The hook reuses the floating pill's paint calls ([FLOATING_PILL_CALL], [FLOATING_PILL_VIEW_CALL]
 * from [SeeThroughTabBar]): each color Messenger reads back to paint the pill goes to
 * LiquidGlassTabBar.color, which answers with the glass color, and the pill's view goes to
 * LiquidGlassTabBar.pill so the glass background (blur + edge highlight) goes in behind the fill.
 */
internal const val LIQUID_GLASS_TAB_BAR = "liquid_glass_tab_bar"
internal const val LIQUID_GLASS_CALL = "Lapp/hushmessenger/extension/LiquidGlassTabBar;->color(I)I"
internal const val LIQUID_GLASS_PILL_CALL = "Lapp/hushmessenger/extension/LiquidGlassTabBar;->pill(Landroid/view/View;)V"

/** The pill's paints, matched by shape and argument, the same set [SeeThroughTabBar.PILL_PAINTS] uses. */
internal val LIQUID_GLASS_PAINTS = listOf(
    "Landroid/graphics/drawable/GradientDrawable;->setColor(I)V" to 1,
    "Landroid/graphics/drawable/GradientDrawable;->setStroke(II)V" to 2,
    "->setOutlineAmbientShadowColor(I)V" to 1,
    "->setOutlineSpotShadowColor(I)V" to 1,
)

private fun Method.pillCode() = implementation?.instructions?.toList().orEmpty()

private fun Instruction.pillString() = ((this as? ReferenceInstruction)?.reference as? StringReference)?.string

private fun Instruction.paints(paint: String): Boolean {
    if (opcode != Opcode.INVOKE_VIRTUAL && opcode != Opcode.INVOKE_VIRTUAL_RANGE) return false
    val called = ((this as ReferenceInstruction).reference as? MethodReference) ?: return false
    val id = "${called.definingClass}->${called.name}(${called.parameterTypes.joinToString("")})${called.returnType}"
    return if (paint.startsWith("->")) id.endsWith(paint) else id == paint
}

/** The register a call passes as its [argument]th, counting the object it's called on as 0. */
private fun Instruction.argumentRegister(argument: Int): Int = when (this) {
    is RegisterRangeInstruction -> startRegister + argument
    is FiveRegisterInstruction -> listOf(registerC, registerD, registerE, registerF, registerG)[argument]
    else -> -1
}

private fun Instruction.writes(register: Int): Boolean {
    if (!opcode.setsRegister() || this !is OneRegisterInstruction) return false
    return registerA == register || (opcode.setsWideRegister() && registerA + 1 == register)
}

private fun Method.logsPillRange() = pillCode().any { it.pillString() == FLOATING_PILL_LOG }

private fun MethodReference.pillKey() = "$definingClass->$name(${parameterTypes.joinToString("")})$returnType"

/** Where the pill's colors are read back, ascending: for each paint, the iget of an int field its color came from. */
internal fun Method.liquidGlassReads(): List<Int>? {
    val code = pillCode()
    if (code.isEmpty()) return null
    val targets = jumpTargets()
    val reads = sortedSetOf<Int>()
    for ((paint, argument) in LIQUID_GLASS_PAINTS) {
        val call = code.indexOfFirst { it.paints(paint) }
        if (call < 0) return null
        val register = code[call].argumentRegister(argument)
        if (register !in 0..255) return null
        val read = (call - 1 downTo 0).firstOrNull { code[it].writes(register) } ?: return null
        val load = code[read]
        if (load.opcode != Opcode.IGET || ((load as ReferenceInstruction).reference as FieldReference).type != "I") return null
        if ((read + 1..call).any { it in targets }) return null
        reads += read
    }
    return reads.toList()
}

/** The one pill paint: the method that logs [FLOATING_PILL_LOG] with the paint's shape. */
internal fun findLiquidGlassPill(classes: Iterable<ClassDef>): List<Method> {
    val logs = classes.flatMap { it.methods }.filter { it.logsPillRange() }
    val called = logs.flatMap { log ->
        log.pillCode().mapNotNull { ((it as? ReferenceInstruction)?.reference as? MethodReference)?.pillKey() }
    }.toSet()
    val owners = called.map { it.substringBefore("->") }.toSet()
    val callees = classes.filter { it.type in owners }.flatMap { it.methods }.filter { it.pillKey() in called }
    val found = (logs + callees).distinct().filter { it.liquidGlassReads() != null }
    return if (found.size == 1) found else emptyList()
}

/** Checks the paint's stock shape before anything is changed, and refuses a shape it doesn't know. */
internal fun MutableMethod.validateLiquidGlassPill(): List<Int> =
    liquidGlassReads() ?: throw PatchException("Messenger controls: the Liquid Glass tab bar's paint changed in ${hookId()}")

/**
 * Each color goes to LiquidGlassTabBar.color the moment it's read back, and the paint goes on with
 * what it answers. Right before the shadow's first call, the pill's view goes to
 * LiquidGlassTabBar.pill so the glass background goes in.
 */
internal fun MutableMethod.injectLiquidGlassPill() {
    val reads = validateLiquidGlassPill()
    val code = implementation!!.instructions.toList()
    // Last first, so the earlier reads keep their indexes.
    for (read in reads.sortedDescending()) {
        val register = (code[read] as OneRegisterInstruction).registerA
        addInstructions(read + 1, """
            invoke-static/range {v$register .. v$register}, $LIQUID_GLASS_CALL
            move-result v$register
        """.trimIndent())
    }
    val now = pillCode()
    val shadow = now.indexOfFirst { it.paints("->setOutlineAmbientShadowColor(I)V") }
    val view = now[shadow].argumentRegister(0)
    addInstructions(shadow, "invoke-static/range {v$view .. v$view}, $LIQUID_GLASS_PILL_CALL")
}
