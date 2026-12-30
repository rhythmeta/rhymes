import SwiftUI

struct CreditAvatar: View {
    let initials: String
    let avatarID: Int?
    let color: Color

    var body: some View {
        ZStack {
            Circle().fill(color.gradient)
            Text(initials).font(.headline.bold()).foregroundStyle(.white)
            if let avatarID {
                AsyncImage(url: URL(string: "https://avatars.githubusercontent.com/u/\(avatarID)?v=4&s=160")) {
                    $0.image?.resizable().scaledToFill()
                }
            }
        }
        .clipShape(.circle)
        .overlay { Circle().strokeBorder(.primary.opacity(0.09)) }
        .accessibilityHidden(true)
    }
}
