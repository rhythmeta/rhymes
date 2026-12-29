import Shared
import SwiftUI

struct HomeProfileFlyingCard: View {
    let progress: CGFloat
    let profile: Profile
    let rating: Double?
    let launchOffset: CGSize
    let destination: CGRect
    let reduceMotion: Bool

    var body: some View {
        let expansion = reduceMotion ? 1 : progress
        let remaining = 1 - expansion
        PlayerCard(profile: profile, rating: rating, accessory: .switchProfile, expansion: expansion)
            .frame(width: destination.width)
            // An avatar resolved mid-flight must inherit the card's current position.
            .geometryGroup()
            .offset(x: destination.minX + launchOffset.width * remaining,
                    y: destination.minY + launchOffset.height * remaining)
            .opacity(reduceMotion ? progress : 1)
            .allowsHitTesting(false)
    }
}
