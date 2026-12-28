// swift-tools-version: 5.9
import PackageDescription

let package = Package(
    name: "Deskmate",
    platforms: [.macOS(.v14)],
    dependencies: [.package(path: "../apple")],
    targets: [
        .executableTarget(name: "Deskmate", dependencies: [.product(name: "DeskmateKit", package: "apple")])
    ]
)
