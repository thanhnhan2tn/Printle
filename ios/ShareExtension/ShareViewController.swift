import UIKit
import Social
import UniformTypeIdentifiers

/// Native iOS Share Extension receiving PDFs & Images into App Group `group.com.tileprint.shared`.
final class ShareViewController: UIViewController {
    private let appGroupID = "group.com.tileprint.shared"

    override func viewDidAppear(_ animated: Bool) {
        super.viewDidAppear(animated)
        handleIncomingItems()
    }

    private func handleIncomingItems() {
        guard let items = extensionContext?.inputItems as? [NSExtensionItem] else {
            extensionContext?.completeRequest(returningItems: nil)
            return
        }
        let group = DispatchGroup()
        for item in items {
            for provider in item.attachments ?? [] {
                if provider.hasItemConformingToTypeIdentifier(UTType.pdf.identifier) {
                    group.enter()
                    provider.loadItem(forTypeIdentifier: UTType.pdf.identifier) { [weak self] obj, _ in
                        if let url = obj as? URL { self?.saveToAppGroup(url: url, name: "shared.pdf") }
                        group.leave()
                    }
                } else if provider.hasItemConformingToTypeIdentifier(UTType.image.identifier) {
                    group.enter()
                    provider.loadItem(forTypeIdentifier: UTType.image.identifier) { [weak self] obj, _ in
                        if let url = obj as? URL { self?.saveToAppGroup(url: url, name: "shared.png") }
                        group.leave()
                    }
                }
            }
        }
        group.notify(queue: .main) { [weak self] in
            self?.extensionContext?.completeRequest(returningItems: nil)
        }
    }

    private func saveToAppGroup(url: URL, name: String) {
        guard let container = FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: appGroupID) else { return }
        let dest = container.appendingPathComponent(name)
        try? FileManager.default.removeItem(at: dest)
        try? FileManager.default.copyItem(at: url, to: dest)
    }
}
