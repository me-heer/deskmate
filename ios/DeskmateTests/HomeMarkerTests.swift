import CoreGraphics
import SwiftUI
import XCTest

@testable import Deskmate

final class HomeMarkerTests: XCTestCase {
    private let phones: [(name: String, size: CGSize)] = [
        ("narrowest iPhone", CGSize(width: 375, height: 667)),
        ("normal iPhone", CGSize(width: 402, height: 874)),
    ]
    private let textSizes: [DynamicTypeSize] = [.large, .xxxLarge]

    private func labelGap(
        size: CGSize, dbm: Int, dynamicTypeSize: DynamicTypeSize
    ) -> CGFloat {
        let pole = HomeMarker.pole(in: size).x
        let you = HomeMarker.youX(width: size.width, dbm: dbm, dynamicTypeSize: dynamicTypeSize)
        let laptopWidth = HomeMarker.labelWidth(
            HomeMarker.laptopText, dynamicTypeSize: dynamicTypeSize)
        let youWidth = HomeMarker.labelWidth(HomeMarker.youText, dynamicTypeSize: dynamicTypeSize)
        return (you - youWidth / 2) - (pole + laptopWidth / 2)
    }

    private func justInsideStop(width: CGFloat, dynamicTypeSize: DynamicTypeSize) -> Int? {
        let stop = HomeMarker.stopX(width: width, dynamicTypeSize: dynamicTypeSize)
        var inside: Int?
        for dbm in stride(from: -35, through: -90, by: -1) {
            if HomeMarker.rawYouX(width: width, dbm: dbm) < stop {
                inside = dbm
            } else {
                break
            }
        }
        return inside
    }

    func testStrongSignalKeepsGapBetweenLabels() {
        for phone in phones {
            for textSize in textSizes {
                for dbm in [-39, -35] {
                    let gap = labelGap(size: phone.size, dbm: dbm, dynamicTypeSize: textSize)
                    XCTAssertGreaterThanOrEqual(
                        gap, HomeMarker.labelGap - 0.001,
                        "\(phone.name) at \(textSize), \(dbm) dBm")
                    XCTAssertLessThanOrEqual(
                        gap, HomeMarker.labelGap + 1,
                        "\(phone.name) at \(textSize), \(dbm) dBm")
                    let pole = HomeMarker.pole(in: phone.size)
                    let you = HomeMarker.youX(
                        width: phone.size.width, dbm: dbm, dynamicTypeSize: textSize)
                    let youWidth = HomeMarker.labelWidth(
                        HomeMarker.youText, dynamicTypeSize: textSize)
                    XCTAssertGreaterThanOrEqual(you - youWidth / 2, pole.x)
                    XCTAssertLessThanOrEqual(you + youWidth / 2, phone.size.width)
                }
            }
        }
    }

    func testJustInsideStopUsesStoppedPosition() throws {
        for phone in phones {
            for textSize in textSizes {
                let dbm = try XCTUnwrap(justInsideStop(width: phone.size.width, dynamicTypeSize: textSize))
                let stop = HomeMarker.stopX(width: phone.size.width, dynamicTypeSize: textSize)
                let raw = HomeMarker.rawYouX(width: phone.size.width, dbm: dbm)
                XCTAssertLessThan(raw, stop)
                let you = HomeMarker.youX(
                    width: phone.size.width, dbm: dbm, dynamicTypeSize: textSize)
                XCTAssertEqual(you, stop, accuracy: 0.001)
                let gap = labelGap(size: phone.size, dbm: dbm, dynamicTypeSize: textSize)
                XCTAssertGreaterThanOrEqual(gap, HomeMarker.labelGap - 0.001)
            }
        }
    }

    func testFartherSignalKeepsExistingPosition() {
        for phone in phones {
            for textSize in textSizes {
                for dbm in [-65, -75] {
                    let d = fieldClamp((Double(-dbm) - 35) / 65)
                    let old = phone.size.width * (0.24 + d + (d > 0.5 ? (d - 0.5) * 0.9 : 0))
                    let you = HomeMarker.youX(
                        width: phone.size.width, dbm: dbm, dynamicTypeSize: textSize)
                    XCTAssertEqual(you, old, accuracy: 0.000001)
                    XCTAssertGreaterThan(you, HomeMarker.stopX(
                        width: phone.size.width, dynamicTypeSize: textSize))
                }
            }
        }
    }

    func testJustOutsideStopKeepsExistingPosition() throws {
        for phone in phones {
            for textSize in textSizes {
                let inside = try XCTUnwrap(
                    justInsideStop(width: phone.size.width, dynamicTypeSize: textSize))
                let outside = inside - 1
                guard outside >= -90 else { continue }
                let stop = HomeMarker.stopX(width: phone.size.width, dynamicTypeSize: textSize)
                let raw = HomeMarker.rawYouX(width: phone.size.width, dbm: outside)
                XCTAssertGreaterThanOrEqual(raw, stop)
                let you = HomeMarker.youX(
                    width: phone.size.width, dbm: outside, dynamicTypeSize: textSize)
                XCTAssertEqual(you, raw, accuracy: 0.000001)
            }
        }
    }

    func testDynamicTypeGrowsLabelWidths() {
        XCTAssertGreaterThan(
            HomeMarker.labelWidth(HomeMarker.laptopText, dynamicTypeSize: .xxxLarge),
            HomeMarker.labelWidth(HomeMarker.laptopText, dynamicTypeSize: .large))
        XCTAssertGreaterThan(
            HomeMarker.labelWidth(HomeMarker.youText, dynamicTypeSize: .xxxLarge),
            HomeMarker.labelWidth(HomeMarker.youText, dynamicTypeSize: .large))
    }

    private let mac = Computer(
        id: "DE5C3A7E-6B1D-4F0A-9C27-5C9BA6001122", name: "MacBook Pro")

    func testStoppedHomeCaseAndMessage() {
        let status = HomeSignal.status(
            bluetoothOn: true,
            locked: false,
            computers: [mac],
            stoppedComputerIDs: [mac.id],
            notHeard: true)
        XCTAssertEqual(status, .stopped("MacBook Pro"))
        XCTAssertEqual(
            HomeSignal.message(for: status),
            "Deskmate isn’t answering on MacBook Pro, so nothing locks. Wake the laptop or open Deskmate on it.")
    }

    func testNotHeardHomeCaseAndMessage() {
        let status = HomeSignal.status(
            bluetoothOn: true,
            locked: false,
            computers: [mac],
            stoppedComputerIDs: [],
            notHeard: true)
        XCTAssertEqual(status, .notHeard)
        XCTAssertEqual(
            HomeSignal.message(for: status),
            "Your apps are open. Your phone can’t hear your laptop. At your desk? Open Deskmate on it.")
    }

    func testHomeSignalNeedsBluetoothOnUnlockedComputerAndSilence() {
        XCTAssertEqual(
            HomeSignal.status(
                bluetoothOn: false, locked: false, computers: [mac],
                stoppedComputerIDs: [mac.id], notHeard: true),
            .none)
        XCTAssertEqual(
            HomeSignal.status(
                bluetoothOn: true, locked: true, computers: [mac],
                stoppedComputerIDs: [mac.id], notHeard: true),
            .none)
        XCTAssertEqual(
            HomeSignal.status(
                bluetoothOn: true, locked: false, computers: [],
                stoppedComputerIDs: [mac.id], notHeard: true),
            .none)
        XCTAssertEqual(
            HomeSignal.status(
                bluetoothOn: true, locked: false, computers: [mac],
                stoppedComputerIDs: [mac.id], notHeard: false),
            .none)
    }

    func testLockingDoesNotEraseStoppedHomeCase() {
        let whileAway = HomeSignal.status(
            bluetoothOn: true, locked: false, computers: [mac],
            stoppedComputerIDs: [mac.id], notHeard: true)
        let whileLocked = HomeSignal.status(
            bluetoothOn: true, locked: true, computers: [mac],
            stoppedComputerIDs: [mac.id], notHeard: true)
        let afterUnlock = HomeSignal.status(
            bluetoothOn: true, locked: false, computers: [mac],
            stoppedComputerIDs: [mac.id], notHeard: true)
        XCTAssertEqual(whileAway, .stopped("MacBook Pro"))
        XCTAssertEqual(whileLocked, .none)
        XCTAssertEqual(afterUnlock, whileAway)
    }
}
