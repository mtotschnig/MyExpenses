#!/usr/bin/env ruby
# frozen_string_literal: true

require "fileutils"
require "yaml"

if ARGV.empty?
  warn "Usage: #{$PROGRAM_NAME} <path-to-unpacked-fontawesome-free-desktop> [version]"
  warn "Example: #{$PROGRAM_NAME} ~/Downloads/fontawesome-free-7.3.1-desktop"
  exit 1
end

fa_dir = File.expand_path(ARGV[0])
version = ARGV[1] || File.basename(fa_dir)[/fontawesome-free-([0-9]+\.[0-9]+\.[0-9]+)/, 1]
if version.nil? || version.empty?
  warn "Could not infer Font Awesome version from '#{fa_dir}'. Pass it explicitly as second argument."
  exit 1
end

repo_root = File.expand_path("../..", __dir__)
icons_yml = File.join(fa_dir, "metadata", "icons.yml")
categories_yml = File.join(fa_dir, "metadata", "categories.yml")
otfs_dir = File.join(fa_dir, "otfs")

[icons_yml, categories_yml, otfs_dir].each do |path|
  unless File.exist?(path)
    warn "Missing expected path: #{path}"
    exit 1
  end
end

icons = YAML.load_file(icons_yml)
categories = YAML.load_file(categories_yml)

major = version.split(".").first
solid_otf = File.join(otfs_dir, "Font Awesome #{major} Free-Solid-900.otf")
brands_otf = File.join(otfs_dir, "Font Awesome #{major} Brands-Regular-400.otf")

[solid_otf, brands_otf].each do |path|
  unless File.exist?(path)
    warn "Missing expected font file: #{path}"
    exit 1
  end
end

font_dir = File.join(repo_root, "myExpenses", "src", "main", "res", "font")
raw_dir = File.join(repo_root, "myExpenses", "src", "main", "res", "raw")

FileUtils.mkdir_p(font_dir)
FileUtils.mkdir_p(raw_dir)

icons_tsv_path = File.join(raw_dir, "fa_icons.tsv")
categories_tsv_path = File.join(raw_dir, "fa_categories.tsv")
labels_tsv_path = File.join(raw_dir, "fa_labels.tsv")

# Warn if any previously bundled canonical icon keys disappeared in this version
if File.exist?(icons_tsv_path)
  previous_keys = File.readlines(icons_tsv_path, chomp: true)
                      .reject { |line| line.empty? || line.start_with?("#") }
                      .map { |line| line.split("\t", 2).first }
  removed_keys = previous_keys - icons.keys
  unless removed_keys.empty?
    warn "WARNING: #{removed_keys.size} previously bundled icon key(s) are no longer canonical in #{version}:"
    removed_keys.each do |key|
      alias_target = icons.find { |_, v| v.dig("aliases", "names")&.include?(key) }&.first
      warn "  #{key} -> #{alias_target || 'NO ALIAS (add manual fallback in IconInfo.kt)'}"
    end
  end
end

# Validate icons & categories
icons.each do |key, value|
  styles = value["styles"] || []
  unless styles.include?("solid") || styles.include?("brands")
    raise "Icon '#{key}' has neither 'solid' nor 'brands' style: #{styles.inspect}"
  end
  unicode = value["unicode"].to_s
  codepoint = unicode.to_i(16)
  if unicode.empty? || codepoint <= 0 || codepoint > 0xFFFF
    raise "Icon '#{key}' has unsupported unicode '#{unicode}'"
  end
  label = value["label"].to_s
  if key.match?(/[\t\r\n]/) || label.match?(/[\t\r\n]/)
    raise "Icon '#{key}' contains tab or newline characters"
  end
end

categories.each do |cat_id, value|
  cat_icons = value["icons"] || []
  missing = cat_icons.reject { |icon| icons.key?(icon) }
  unless missing.empty?
    raise "Category '#{cat_id}' references unknown icon(s): #{missing.inspect}"
  end
  label = value["label"].to_s
  if cat_id.match?(/[\t\r\n]/) || label.match?(/[\t\r\n]/)
    raise "Category '#{cat_id}' contains tab or newline characters"
  end
end

# Copy OTF font files
FileUtils.cp(solid_otf, File.join(font_dir, "fa_solid_900.otf"))
FileUtils.cp(brands_otf, File.join(font_dir, "fa_brands_400.otf"))

# Write fa_icons.tsv
File.open(icons_tsv_path, "w:UTF-8") do |f|
  f.puts "# Font Awesome Free #{version}"
  f.puts "# Format: key<TAB>unicodeHex<TAB>isBrand(0|1)"
  icons.each do |key, value|
    unicode = value["unicode"].rjust(4, "0")
    is_brand = value["styles"].include?("brands") ? "1" : "0"
    f.puts "#{key}\t#{unicode}\t#{is_brand}"
  end
end

# Write fa_categories.tsv
File.open(categories_tsv_path, "w:UTF-8") do |f|
  f.puts "# Font Awesome Free #{version}"
  f.puts "# Format: categoryId<TAB>commaSeparatedIconKeys"
  categories.each do |cat_id, value|
    f.puts "#{cat_id}\t#{value['icons'].join(',')}"
  end
end

# Write fa_labels.tsv
File.open(labels_tsv_path, "w:UTF-8") do |f|
  f.puts "# Font Awesome Free #{version}"
  f.puts "# Format: key<TAB>label (category labels are prefixed with 'category:')"
  categories.each do |cat_id, value|
    f.puts "category:#{cat_id}\t#{value['label']}"
  end
  icons.each do |key, value|
    f.puts "#{key}\t#{value['label']}"
  end
end

brand_count = icons.count { |_, v| v["styles"].include?("brands") }
puts "Generated Font Awesome Free #{version} assets:"
puts "  Icons:      #{icons.size} (#{brand_count} brands, #{icons.size - brand_count} solid)"
puts "  Categories: #{categories.size}"
puts "  Fonts:      fa_solid_900.otf, fa_brands_400.otf"
puts "  Data files: res/raw/fa_icons.tsv, res/raw/fa_categories.tsv, res/raw/fa_labels.tsv"
