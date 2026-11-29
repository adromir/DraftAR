package com.example.domain

import com.example.ar.Point3D

/**
 * Immutable Command interface for reversible editing operations on state [S].
 */
interface StateCommand<S> {
    val description: String
    fun execute(state: S): S
    fun undo(state: S): S
}

/**
 * Bounded command-pattern history stack supporting multi-level undo/redo and coalesced gesture recording.
 */
class CommandHistoryManager<S>(
    private val maxDepth: Int = 60
) {
    private val undoStack = ArrayDeque<StateCommand<S>>()
    private val redoStack = ArrayDeque<StateCommand<S>>()

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()
    val undoCount: Int get() = undoStack.size
    val redoCount: Int get() = redoStack.size
    val nextUndoDescription: String? get() = undoStack.lastOrNull()?.description
    val nextRedoDescription: String? get() = redoStack.lastOrNull()?.description

    /** Executes [command] against [currentState], records it for undo, and clears any redo branch. */
    fun execute(command: StateCommand<S>, currentState: S): S {
        val nextState = command.execute(currentState)
        pushUndo(command)
        redoStack.clear()
        return nextState
    }

    /**
     * Records a command whose effect has already been applied live (e.g., at the end of a
     * continuous room drag gesture) so the entire gesture reverts as one atomic undo step.
     */
    fun recordExecuted(command: StateCommand<S>) {
        pushUndo(command)
        redoStack.clear()
    }

    /** Reverts the most recent command and pushes it onto the redo stack. */
    fun undo(currentState: S): Pair<S, String>? {
        val cmd = undoStack.removeLastOrNull() ?: return null
        val restored = cmd.undo(currentState)
        redoStack.addLast(cmd)
        return restored to cmd.description
    }

    /** Re-applies the most recently undone command and pushes it back onto the undo stack. */
    fun redo(currentState: S): Pair<S, String>? {
        val cmd = redoStack.removeLastOrNull() ?: return null
        val redone = cmd.execute(currentState)
        pushUndo(cmd)
        return redone to cmd.description
    }

    fun clear() {
        undoStack.clear()
        redoStack.clear()
    }

    private fun pushUndo(command: StateCommand<S>) {
        if (undoStack.size >= maxDepth) {
            undoStack.removeFirst()
        }
        undoStack.addLast(command)
    }
}

// =========================================================================
// AR Scanning Process State & Commands
// =========================================================================

data class ArScanSnapshot(
    val corners3D: List<Point3D> = emptyList(),
    val openings: List<WallOpening> = emptyList()
)

class PlaceArCornerCommand(
    private val corner: Point3D,
    cornerNumber: Int
) : StateCommand<ArScanSnapshot> {
    override val description: String = "Place Corner $cornerNumber"

    override fun execute(state: ArScanSnapshot): ArScanSnapshot =
        state.copy(corners3D = state.corners3D + corner)

    override fun undo(state: ArScanSnapshot): ArScanSnapshot {
        if (state.corners3D.isEmpty()) return state
        val remaining = state.corners3D.dropLast(1)
        val validOpenings = state.openings.filter { it.wallIndex < remaining.size }
        return state.copy(corners3D = remaining, openings = validOpenings)
    }
}

class PlaceArOpeningCommand(
    private val opening: WallOpening
) : StateCommand<ArScanSnapshot> {
    override val description: String = "Place ${opening.type.label} on Wall ${opening.wallIndex + 1}"

    override fun execute(state: ArScanSnapshot): ArScanSnapshot =
        state.copy(openings = state.openings + opening)

    override fun undo(state: ArScanSnapshot): ArScanSnapshot =
        state.copy(openings = state.openings.filterNot { it.id == opening.id })
}

class ClearArScanCommand(
    private val previousSnapshot: ArScanSnapshot
) : StateCommand<ArScanSnapshot> {
    override val description: String = "Clear Scan (${previousSnapshot.corners3D.size} corners)"

    override fun execute(state: ArScanSnapshot): ArScanSnapshot = ArScanSnapshot()

    override fun undo(state: ArScanSnapshot): ArScanSnapshot = previousSnapshot
}

// =========================================================================
// Blueprint 2D Floorplan Editing Commands
// =========================================================================

class AddRoomCommand(
    private val room: Room
) : StateCommand<List<Room>> {
    override val description: String = "Add ${room.name}"

    override fun execute(state: List<Room>): List<Room> = state + room

    override fun undo(state: List<Room>): List<Room> = state.filterNot { it.id == room.id }
}

class DeleteRoomCommand(
    private val room: Room,
    private val originalIndex: Int
) : StateCommand<List<Room>> {
    override val description: String = "Delete ${room.name}"

    override fun execute(state: List<Room>): List<Room> = state.filterNot { it.id == room.id }

    override fun undo(state: List<Room>): List<Room> {
        val mutable = state.toMutableList()
        val insertIdx = originalIndex.coerceIn(0, mutable.size)
        mutable.add(insertIdx, room)
        return mutable
    }
}

class TransformRoomCommand(
    private val roomId: String,
    private val beforeOffsetX: Double,
    private val beforeOffsetY: Double,
    private val beforeRotationDeg: Double,
    private val afterOffsetX: Double,
    private val afterOffsetY: Double,
    private val afterRotationDeg: Double,
    override val description: String
) : StateCommand<List<Room>> {
    override fun execute(state: List<Room>): List<Room> = state.map { r ->
        if (r.id == roomId) {
            r.copy(offsetX = afterOffsetX, offsetY = afterOffsetY, rotationDeg = afterRotationDeg)
        } else {
            r
        }
    }

    override fun undo(state: List<Room>): List<Room> = state.map { r ->
        if (r.id == roomId) {
            r.copy(offsetX = beforeOffsetX, offsetY = beforeOffsetY, rotationDeg = beforeRotationDeg)
        } else {
            r
        }
    }
}

class UpdateRoomCommand(
    private val roomId: String,
    private val beforeRoom: Room,
    private val afterRoom: Room,
    override val description: String
) : StateCommand<List<Room>> {
    override fun execute(state: List<Room>): List<Room> = state.map { if (it.id == roomId) afterRoom else it }

    override fun undo(state: List<Room>): List<Room> = state.map { if (it.id == roomId) beforeRoom else it }
}

class ReplaceAllRoomsCommand(
    private val beforeRooms: List<Room>,
    private val afterRooms: List<Room>,
    override val description: String
) : StateCommand<List<Room>> {
    override fun execute(state: List<Room>): List<Room> = afterRooms

    override fun undo(state: List<Room>): List<Room> = beforeRooms
}
