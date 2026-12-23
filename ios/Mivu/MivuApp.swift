import SwiftUI

@main
struct MivuApp: App {
    @UIApplicationDelegateAdaptor private var appDelegate: MivuAppDelegate
    var body: some Scene {
        WindowGroup {
            root.task { _ = await PipRenderer.load() } // so no screen has to wait for Pip
        }
    }

    @ViewBuilder private var root: some View {
        #if DEBUG
        if CommandLine.arguments.contains("-PipRigPreview") { PipRigPreview() } else { diary }
        #else
        diary
        #endif
    }

    @ViewBuilder private var diary: some View {
        if DiaryLaunch.shouldLaunchDiary { DiaryRootView() }
        else { Color.clear }
    }
}
