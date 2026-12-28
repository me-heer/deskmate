import CoreGraphics
import Foundation

/// The needle field of the Field look. The grid, springs, wave front, wind, masking and colors follow
/// `field/app.js` in the design kit.
///
/// The grid is built once for a size. `advance` updates every needle in place, and `draw` paints the
/// needles into one Core Graphics context, so a frame allocates nothing per needle.
public final class FieldNeedles {
    public struct Node {
        public var x: Double
        public var y: Double
        public var angle: Double = 0
        public var velocity: Double = 0
        public var mask: Double = 0
        public var looseness: Double = 0
        public var goal: Double = 0
        public var seed: Double = 0
        public var length: Double = 0
        public var color: Int = 0
    }

    public enum Mode {
        case field
        case distance
    }

    public private(set) var nodes: [Node] = []
    public private(set) var width: Double = 0
    public private(set) var height: Double = 0

    /// Where the laptop sits. The state wave spreads from here.
    public var pole = CGPoint.zero
    /// On Home, the phone sits here too and bends the held needles.
    public var you: CGPoint?
    /// False while held (at the desk), true while loose (away).
    public var free = false
    /// All needles lie flat, ink and still. Use it when there is no field yet.
    public var idle = false
    public var reducedMotion = false
    /// 0 away from the edge, 1 right at it. Makes the held needles tremble.
    public var near: Double = 0
    public var mode: Mode = .field
    public var ringRadius: Double = 0
    /// 0 to 1 while measuring, negative otherwise.
    public var measureProgress: Double = -1
    public var clearRects: [CGRect] = []
    public var holeRadius: Double = 0
    public var touch = CGPoint.zero
    public var touchStrength: Double = 0
    /// Distance and the computer window pulse the held needles a little.
    public var pulseHeld = false
    /// Set on first appearance or when a reduced-motion state changes, to snap orientation.
    public var fresh = false

    public private(set) var time: Double = 0

    private var front: Double = 0
    private var lastFree = false
    private var hasDrawn = false

    public init() {}

    // MARK: Grid

    public func resize(width newWidth: Double, height newHeight: Double) {
        guard newWidth > 0, newHeight > 0 else { return }
        if abs(newWidth - width) < 0.01, abs(newHeight - height) < 0.01, !nodes.isEmpty { return }
        width = newWidth
        height = newHeight

        let spacing = 19.0
        let rowStep = spacing * 0.88
        let old = nodes
        var rebuilt: [Node] = []
        rebuilt.reserveCapacity(Int((newWidth / spacing + 3) * (newHeight / rowStep + 3)))
        var index = 0
        var row = 0
        var y = spacing * 0.4
        while y < newHeight + spacing {
            var x = Double(row % 2) * spacing * 0.5 - 2
            while x < newWidth + spacing {
                if index < old.count {
                    var node = old[index]
                    node.x = x
                    node.y = y
                    rebuilt.append(node)
                } else {
                    let seed = sin(Double(index + 1) * 91.7) * 0.5 + 0.5
                    let start = free ? 1.0 : 0.0
                    rebuilt.append(
                        Node(
                            x: x, y: y, angle: 0, velocity: 0, mask: 0, looseness: start, goal: start,
                            seed: seed, length: 0, color: free ? 1 : 0))
                }
                index += 1
                x += spacing
            }
            row += 1
            y += rowStep
        }
        nodes = rebuilt
    }

    // MARK: Animation

    /// Advances the field and computes each needle's angle, length and color.
    public func advance(dt: Double) {
        guard !nodes.isEmpty else { return }
        if idle || reducedMotion {
            prepareStatic()
            return
        }

        time += dt
        if !hasDrawn {
            hasDrawn = true
            lastFree = free
            front = 0
            fresh = true
        } else if free != lastFree {
            lastFree = free
            front = 0
        }
        front += dt * 620

        let targetGoal = free ? 1.0 : 0.0
        let poleX = Double(pole.x)
        let poleY = Double(pole.y)
        let youX = you.map { Double($0.x) }
        let youY = you.map { Double($0.y) }
        let isNearEdge = min(max(near, 0), 1)
        let touchX = Double(touch.x)
        let touchY = Double(touch.y)
        let touchZ = min(max(touchStrength, 0), 1)
        let isDistance = mode == .distance
        let ringR = ringRadius
        let measure = measureProgress
        let freshNow = fresh
        let lineSpacingSmooth = 6.0
        let lineSpacingFade = 26.0
        let hole = holeRadius
        let rects = clearRects
        let pulse = pulseHeld
        let nearTime = time

        for i in nodes.indices {
            let nx = nodes[i].x
            let ny = nodes[i].y
            let seed = nodes[i].seed
            let dx = nx - poleX
            let dy = ny - poleY
            let r = max(sqrt(dx * dx + dy * dy), 1)

            var goal: Double
            if isDistance {
                if measure >= 0 {
                    var a = atan2(dx, -dy)
                    if a < 0 { a += 2 * Double.pi }
                    goal = (a / (2 * Double.pi)) < measure ? 0 : 1
                } else {
                    goal = r < ringR ? 0 : 1
                }
            } else if front > r || freshNow {
                goal = targetGoal
            } else {
                goal = nodes[i].goal
            }
            nodes[i].goal = goal

            var looseness = nodes[i].looseness
            looseness += (goal - looseness) * min(1, dt * 7)
            nodes[i].looseness = looseness

            var fx = dx / (r * r)
            var fy = dy / (r * r)
            if let youX, let youY {
                let bx = nx - youX
                let by = ny - youY
                let br = max(bx * bx + by * by, 1)
                fx -= bx / br
                fy -= by / br
            }

            var aim: Double
            if goal > 0.5 {
                aim =
                    sin(nx * 0.011 + nearTime * 0.32) * 1.1
                    + sin(ny * 0.013 - nearTime * 0.24 + nx * 0.004) * 1.0
                    + 0.9
                    + (seed - 0.5) * 0.35
            } else {
                aim = atan2(fy, fx)
                if !isDistance {
                    aim += isNearEdge * sin(seed * 40 + nearTime * 5) * 0.34
                }
            }

            if touchZ > 0.02 {
                let tx = nx - touchX
                let ty = ny - touchY
                let q = touchZ * exp(-(tx * tx + ty * ty) / 9000)
                if q > 0.03 {
                    let tangent = atan2(ty, tx) + Double.pi / 2
                    aim += angleDelta(tangent - aim) * q
                }
            }

            if freshNow {
                nodes[i].angle = aim
                nodes[i].velocity = 0
            } else {
                let stiffness = goal > 0.5 ? 26.0 : 130.0
                let damping = 2 * sqrt(stiffness) * 0.62
                var v = nodes[i].velocity
                v += (angleDelta(aim - nodes[i].angle) * stiffness - v * damping) * dt
                var a = nodes[i].angle + v * dt
                // Keep angles bounded without changing the wrapped direction.
                if a > Double.pi * 2 { a -= Double.pi * 2 }
                if a < -Double.pi * 2 { a += Double.pi * 2 }
                nodes[i].velocity = v
                nodes[i].angle = a
            }

            var mask = 1.0
            for rect in rects {
                let ex = max(max(Double(rect.minX) - nx, 0), nx - Double(rect.maxX))
                let ey = max(max(Double(rect.minY) - ny, 0), ny - Double(rect.maxY))
                let edge = sqrt(ex * ex + ey * ey)
                mask = min(mask, smooth(lineSpacingSmooth, lineSpacingFade, edge))
            }
            if hole > 0 {
                mask = min(mask, smooth(hole, hole + 16, r))
            }
            let currentMask = nodes[i].mask
            nodes[i].mask = currentMask + (mask - currentMask) * min(1, dt * 9 + (freshNow ? 1 : 0))

            finish(
                index: i, looseness: looseness, mask: nodes[i].mask, r: r,
                pulse: isDistance || pulse, time: nearTime)
        }
        fresh = false
    }

    /// Draws the still state for idle needles or reduced motion, with no easing in flight.
    public func prepareStatic() {
        guard !nodes.isEmpty else { return }
        if reducedMotion { time = 0 }
        let targetGoal = free ? 1.0 : 0.0
        let poleX = Double(pole.x)
        let poleY = Double(pole.y)
        let youX = you.map { Double($0.x) }
        let youY = you.map { Double($0.y) }
        let isDistance = mode == .distance
        let ringR = ringRadius
        let measure = measureProgress
        let hole = holeRadius
        let rects = clearRects
        let isReduced = reducedMotion

        for i in nodes.indices {
            let nx = nodes[i].x
            let ny = nodes[i].y
            let seed = nodes[i].seed
            let dx = nx - poleX
            let dy = ny - poleY
            let r = max(sqrt(dx * dx + dy * dy), 1)

            if idle {
                nodes[i].goal = 0
                nodes[i].looseness = 0
                nodes[i].angle = 0
                nodes[i].velocity = 0
            } else if isReduced {
                var goal: Double
                if isDistance {
                    if measure >= 0 {
                        var a = atan2(dx, -dy)
                        if a < 0 { a += 2 * Double.pi }
                        goal = (a / (2 * Double.pi)) < measure ? 0 : 1
                    } else {
                        goal = r < ringR ? 0 : 1
                    }
                } else {
                    goal = targetGoal
                }
                nodes[i].goal = goal
                nodes[i].looseness = goal
                if goal > 0.5 {
                    nodes[i].angle =
                        sin(nx * 0.011) * 1.1 + sin(ny * 0.013 + nx * 0.004) * 1.0 + 0.9
                        + (seed - 0.5) * 0.35
                } else {
                    var fx = dx / (r * r)
                    var fy = dy / (r * r)
                    if let youX, let youY {
                        let bx = nx - youX
                        let by = ny - youY
                        let br = max(bx * bx + by * by, 1)
                        fx -= bx / br
                        fy -= by / br
                    }
                    nodes[i].angle = atan2(fy, fx)
                }
                nodes[i].velocity = 0
            } else {
                nodes[i].goal = targetGoal
                nodes[i].looseness = idle ? 0 : nodes[i].looseness
            }

            var mask = 1.0
            for rect in rects {
                let ex = max(max(Double(rect.minX) - nx, 0), nx - Double(rect.maxX))
                let ey = max(max(Double(rect.minY) - ny, 0), ny - Double(rect.maxY))
                let edge = sqrt(ex * ex + ey * ey)
                mask = min(mask, smooth(6, 26, edge))
            }
            if hole > 0 {
                mask = min(mask, smooth(hole, hole + 16, r))
            }
            nodes[i].mask = mask
            finish(
                index: i, looseness: nodes[i].looseness, mask: mask, r: r, pulse: false, time: time)
        }
    }

    private func finish(
        index i: Int, looseness: Double, mask: Double, r: Double, pulse: Bool, time: Double
    ) {
        var length = (14.5 + (13.0 - 14.5) * looseness) * mask
        if looseness < 0.5, pulse {
            length *= 0.72 + 0.28 * sin(r * 0.06 - time * 3.2)
        }
        if mask < 0.001 && length < 3.5 {
            nodes[i].length = 0
            nodes[i].color = 0
            return
        }
        nodes[i].length = length
        if looseness < 0.5 {
            nodes[i].color = 0
        } else {
            let nx = nodes[i].x
            let ny = nodes[i].y
            let z =
                sin(nx * 0.0125 + 1.7 + time * 0.07)
                + sin(ny * 0.0105 + nx * 0.004 - time * 0.05)
                + (nodes[i].seed - 0.5) * 0.5
            let bucket = Int(floor((z + 1.7) / 0.85))
            nodes[i].color = 1 + min(3, max(0, bucket))
        }
    }

    // MARK: Drawing

    /// Draws every needle in one pass per color. The palette is `[ink, loose, loose, loose, loose]`.
    public func draw(in context: CGContext, colors: [CGColor]) {
        guard !nodes.isEmpty, colors.count == 5 else { return }
        context.saveGState()
        context.setLineCap(.round)
        for colorIndex in 0..<5 {
            if colorIndex >= colors.count { break }
            context.setStrokeColor(colors[colorIndex])
            context.setLineWidth(colorIndex == 0 ? 1.7 : 2.4)
            context.beginPath()
            var drew = false
            for node in nodes {
                guard node.color == colorIndex, node.length >= 3.5 else { continue }
                let half = node.length * 0.5
                let c = cos(node.angle) * half
                let s = sin(node.angle) * half
                context.move(to: CGPoint(x: node.x - c, y: node.y - s))
                context.addLine(to: CGPoint(x: node.x + c, y: node.y + s))
                drew = true
            }
            if drew { context.strokePath() }
        }
        context.restoreGState()
    }
}

// MARK: - Math

@inline(__always)
private func smooth(_ a: Double, _ b: Double, _ x: Double) -> Double {
    let t = min(max((x - a) / (b - a), 0), 1)
    return t * t * (3 - 2 * t)
}

/// Wraps an angle difference into [-π/2, π/2], because a needle has no front or back.
@inline(__always)
private func angleDelta(_ a: Double) -> Double {
    var value = (a + Double.pi / 2).truncatingRemainder(dividingBy: Double.pi)
    if value < 0 { value += Double.pi }
    return value - Double.pi / 2
}
