import sys
cols=[('#3FC24E','#1E7A2A'),('#E8473C','#8E1F18'),('#4C8DF0','#1E4B9A'),('#B266E0','#5E2A86')]
def sword(i,ang):
    c1,c2=cols[i]
    return f'''
  <g transform="rotate({ang})">
    <path d="M0,-4 L6,-13 L6,-44 L-6,-44 L-6,-13 Z" fill="url(#blade)" stroke="#1A222B" stroke-width="1.6"/>
    <path d="M0,-9 L0,-43" stroke="#7E8C9B" stroke-width="1.3"/>
    <path d="M-15,-44 Q-9,-49 0,-47.5 Q9,-49 15,-44 Q16,-49.5 12.5,-51.5 Q6,-51 0,-52 Q-6,-51 -12.5,-51.5 Q-16,-49.5 -15,-44 Z" fill="url(#gold)" stroke="#4A320A" stroke-width="1.4"/>
    <circle cx="0" cy="-48.8" r="2.4" fill="{c1}" stroke="#5A3F0E" stroke-width="0.6"/>
    <rect x="-4" y="-66" width="8" height="15" rx="1.6" fill="{c1}" stroke="{c2}" stroke-width="0.9"/>
    <path d="M-4,-62 L4,-60 M-4,-58 L4,-56 M-4,-54 L4,-52" stroke="{c2}" stroke-width="1.1"/>
    <path d="M0,-75 L5.5,-69.5 L0,-64 L-5.5,-69.5 Z" fill="url(#gold)" stroke="#4A320A" stroke-width="1.4"/>
    <path d="M0,-72.5 L2.6,-69.5 L0,-66.5 L-2.6,-69.5 Z" fill="{c1}"/>
  </g>'''
fg=f'''<svg xmlns="http://www.w3.org/2000/svg" width="108" height="108" viewBox="0 0 108 108">
 <defs>
  <linearGradient id="blade" x1="0" y1="0" x2="1" y2="0"><stop offset="0" stop-color="#FFFFFF"/><stop offset="0.5" stop-color="#DCE5EE"/><stop offset="0.51" stop-color="#AEBBC8"/><stop offset="1" stop-color="#8C99A7"/></linearGradient>
  <linearGradient id="gold" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#FFF1B0"/><stop offset="0.45" stop-color="#F2C24B"/><stop offset="1" stop-color="#A8721A"/></linearGradient>
  <radialGradient id="glow"><stop offset="0" stop-color="#FFFBE0" stop-opacity="1"/><stop offset="0.35" stop-color="#FFE07A" stop-opacity="0.85"/><stop offset="1" stop-color="#FFC63A" stop-opacity="0"/></radialGradient>
 </defs>
 <filter id="sh" x="-20%" y="-20%" width="140%" height="140%"><feGaussianBlur stdDeviation="1.6"/></filter>
 <circle cx="54" cy="54" r="19" fill="url(#glow)"/>
 <g transform="translate(54,54) scale(0.43)">
  {sword(0,-45)}{sword(1,45)}{sword(2,135)}{sword(3,225)}
 </g>
 <path d="M54,44 L55.6,52.4 L64,54 L55.6,55.6 L54,64 L52.4,55.6 L44,54 L52.4,52.4 Z" fill="#FFFFFF"/>
 <circle cx="54" cy="54" r="2.2" fill="#FFFFFF"/>
</svg>'''
bg='''<svg xmlns="http://www.w3.org/2000/svg" width="108" height="108" viewBox="0 0 108 108">
 <defs>
  <radialGradient id="bg" cx="0.5" cy="0.45" r="0.7"><stop offset="0" stop-color="#2F8A57"/><stop offset="0.55" stop-color="#145234"/><stop offset="1" stop-color="#061A10"/></radialGradient>
 </defs>
 <rect width="108" height="108" fill="url(#bg)"/>
 <g fill="none" stroke="#E9C35A" stroke-opacity="0.18" stroke-width="0.6">
  <path d="M54,14 L94,54 L54,94 L14,54 Z"/><path d="M54,22 L86,54 L54,86 L22,54 Z"/>
 </g>
 <circle cx="54" cy="54" r="31.5" fill="none" stroke="#E9C35A" stroke-opacity="0.55" stroke-width="1.1"/>
 <circle cx="54" cy="54" r="29.3" fill="none" stroke="#E9C35A" stroke-opacity="0.25" stroke-width="0.5"/>
</svg>'''
open('icon_fg.svg','w').write(fg);open('icon_bg.svg','w').write(bg)
