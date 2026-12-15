package de.mineking.hexo.board

const val DEFAULT_PLACEMENT_RADIUS = 8

fun Board.isWithinPlacementRadius(coordinate: CellCoordinate): Boolean {
    val occupied = cells.filterValues { it.owner != null }.keys
    if (occupied.isEmpty()) return coordinate == CellCoordinate.Zero

    return occupied.any { it.distanceTo(coordinate) <= DEFAULT_PLACEMENT_RADIUS }
}
