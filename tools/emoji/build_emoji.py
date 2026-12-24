#!/usr/bin/env python3
"""Builds app/src/main/assets/emoji.txt for the emoji keyboard.

Order, categories and skin-tone variants: ios-26.5-order.json (dumped from the
iOS 26.5 simulator with `KBRef -emojidump 1`). Names: Unicode emoji-test 15.0
plus names_extra.py for newer emoji. Persian words: fa-keywords.txt.

Output, one record per line:
    =recent <30 default "Frequently Used" emoji>
    #<category>
    <emoji> TAB <english words> TAB <persian words> TAB <skin variants>
Variants are 5 entries (light..dark) or 25 (left tone x right tone, row major).
"""
import json
import os
import re
import unicodedata

from names_extra import EXTRA

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, '..', '..', 'app', 'src', 'main', 'assets', 'emoji.txt')

# iOS category type -> our id, in the order of the category bar.
CATEGORIES = [(1, 'people'), (2, 'nature'), (3, 'food'), (5, 'activity'),
              (6, 'travel'), (10, 'objects'), (11, 'symbols'), (7, 'flags')]

# Extra English words people type that are not part of the Unicode name.
EN_EXTRA = {
    'face with tears of joy': 'laugh lol funny cry haha',
    'rolling on the floor laughing': 'rofl lol funny haha',
    'grinning face': 'happy smile',
    'smiling face with smiling eyes': 'happy blush',
    'smiling face with heart-eyes': 'love crush',
    'smiling face with hearts': 'love adore',
    'face blowing a kiss': 'love muah',
    'loudly crying face': 'sad sob tears',
    'crying face': 'sad tear',
    'pleading face': 'puppy eyes please',
    'thinking face': 'hmm wonder',
    'face with rolling eyes': 'eyeroll whatever',
    'smirking face': 'smug flirt',
    'unamused face': 'meh annoyed',
    'sleeping face': 'zzz tired',
    'enraged face': 'angry mad rage',
    'angry face': 'mad',
    'face screaming in fear': 'scared shocked omg',
    'exploding head': 'mind blown shocked',
    'partying face': 'celebrate birthday party',
    'smiling face with sunglasses': 'cool',
    'face with medical mask': 'sick covid',
    'pile of poo': 'poop',
    'skull': 'dead death',
    'thumbs up': 'yes like good ok approve +1',
    'thumbs down': 'no dislike bad -1',
    'OK hand': 'okay perfect',
    'folded hands': 'thanks please pray high five namaste',
    'clapping hands': 'applause bravo congrats',
    'waving hand': 'hello hi bye',
    'flexed biceps': 'strong muscle gym',
    'victory hand': 'peace',
    'handshake': 'deal agreement',
    'eyes': 'look see watching',
    'red heart': 'love like',
    'broken heart': 'sad breakup',
    'two hearts': 'love',
    'sparkling heart': 'love',
    'fire': 'hot lit flame',
    'hundred points': '100 perfect score',
    'party popper': 'celebrate congrats tada',
    'confetti ball': 'celebrate party',
    'birthday cake': 'happy birthday party',
    'wrapped gift': 'present birthday',
    'sparkles': 'stars shine magic',
    'high voltage': 'lightning flash zap',
    'check mark button': 'yes done ok correct tick',
    'check mark': 'yes done tick',
    'cross mark': 'no wrong x',
    'warning': 'caution alert',
    'light bulb': 'idea',
    'money bag': 'cash rich',
    'dollar banknote': 'money cash',
    'hot beverage': 'coffee tea drink',
    'beer mug': 'drink',
    'pizza': 'food',
    'soccer ball': 'football sport',
    'automobile': 'car',
    'airplane': 'plane flight travel',
    'rocket': 'launch space ship',
    'mobile phone': 'iphone cell',
    'laptop': 'computer',
    'house': 'home',
    'envelope': 'mail letter',
    'locked': 'lock secure',
    'magnifying glass tilted left': 'search find zoom',
    'magnifying glass tilted right': 'search find zoom',
    'gear': 'settings',
    'bell': 'notification',
    'calendar': 'date',
    'pushpin': 'pin location',
    'round pushpin': 'pin location map',
    'see-no-evil monkey': 'shy hide',
    'face with hand over mouth': 'oops giggle',
    'face without mouth': 'speechless',
    'upside-down face': 'silly sarcasm',
    'winking face': 'wink',
    'kiss mark': 'lips love',
    'index pointing up': 'point',
}

FA_DIGITS = str.maketrans('0123456789', '۰۱۲۳۴۵۶۷۸۹')
CLOCK = {'one': 1, 'two': 2, 'three': 3, 'four': 4, 'five': 5, 'six': 6, 'seven': 7,
         'eight': 8, 'nine': 9, 'ten': 10, 'eleven': 11, 'twelve': 12}


def strip(s):
    return s.replace('️', '')


def load_names():
    names, full = {}, {}
    pattern = re.compile(r'^([0-9A-F ]+?)\s*;\s*([a-z-]+)\s*#\s*\S+\s+E[\d.]+\s+(.*)$')
    with open(os.path.join(HERE, 'emoji-test-15.0.txt'), encoding='utf-8') as f:
        for line in f:
            m = pattern.match(line.rstrip('\n'))
            if not m:
                continue
            cps, status, name = m.groups()
            s = ''.join(chr(int(x, 16)) for x in cps.split())
            key = strip(s)
            if key not in names or status == 'fully-qualified':
                names[key] = name
            if status == 'fully-qualified':
                full[key] = s
    for k, v in EXTRA.items():
        names[strip(k)] = v
    return names, full


def load_fa():
    fa = {}
    with open(os.path.join(HERE, 'fa-keywords.txt'), encoding='utf-8') as f:
        for line in f:
            line = line.rstrip('\n')
            if not line or line.startswith('#'):
                continue
            key, words = line.split('=', 1)
            fa[key] = words
    return fa


def name_of(names, e):
    k = strip(e)
    if k in names:
        return names[k]
    if k.endswith('‍➡') and k[:-2] in names:
        return names[k[:-2]] + ' facing right'
    raise KeyError('no name for %r' % e)


def concept(name):
    name = name.replace(' facing right', '')
    m = re.match(r'^(man|woman|person)(?::? )(.*)$', name)
    return (m.group(2), m.group(1)) if m else (name, None)


def persian(fa, name):
    key, gender = concept(name)
    if key in fa:
        words = fa[key]
    elif key.startswith('keycap: '):
        words = 'عدد دکمه ' + key[8:].translate(FA_DIGITS)
    else:
        m = re.match(r'^(\w+)(?: o’clock|-thirty)$', key)
        if not m:
            raise KeyError('no Persian words for %r' % key)
        hour = str(CLOCK[m.group(1)]).translate(FA_DIGITS)
        words = 'ساعت زمان ' + hour + (' و نیم' if key.endswith('-thirty') else '')
    if gender == 'man':
        words += ' مرد'
    elif gender == 'woman':
        words += ' زن خانم'
    return words


def english(name):
    key, gender = concept(name)
    words = name.replace('flag: ', 'flag ')
    words = words.replace('“', '').replace('”', '').replace('’', "'")
    words = re.sub(r'[:,()]', ' ', words)
    extra = EN_EXTRA.get(key)
    if extra:
        words += ' ' + extra
    words = ' '.join(words.split()).lower()
    # plain ASCII so that "pinata" finds "piñata"
    return ''.join(c for c in unicodedata.normalize('NFKD', words) if not unicodedata.combining(c))


def main():
    names, full = load_names()
    fa = load_fa()
    with open(os.path.join(HERE, 'ios-26.5-order.json'), encoding='utf-8') as f:
        data = {c['type']: c['emoji'] for c in json.load(f)}

    def qualified(e):
        return full.get(strip(e), e) if len(full.get(strip(e), e)) >= len(e) else e

    lines = ['=recent ' + ' '.join(qualified(e) for e, _ in data[9])]
    used = set()
    count = 0
    for kind, ident in CATEGORIES:
        lines.append('#' + ident)
        for e, variants in data[kind]:
            name = name_of(names, e)
            tones = []
            if len(variants) == 6:
                assert strip(variants[0]) == strip(e), (e, variants)
                tones = [qualified(v) for v in variants[1:]]
            elif variants:
                assert len(variants) == 25, (e, len(variants))
                tones = [qualified(v) for v in variants]
            fa_words = '' if kind == 7 else persian(fa, name)
            if kind != 7:
                used.add(concept(name)[0])
            lines.append('\t'.join([qualified(e), english(name), fa_words, ' '.join(tones)]))
            count += 1
    unused = sorted(set(fa) - used)
    if unused:
        print('unused Persian entries:', unused)
    with open(OUT, 'w', encoding='utf-8') as f:
        f.write('\n'.join(lines) + '\n')
    print(count, 'emoji,', os.path.getsize(OUT), 'bytes ->', os.path.relpath(OUT, HERE))


if __name__ == '__main__':
    main()
