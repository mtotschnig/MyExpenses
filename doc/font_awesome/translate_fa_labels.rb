#!/usr/bin/env ruby
# frozen_string_literal: true

require "fileutils"
require "json"
require "net/http"
require "optparse"
require "tmpdir"
require "uri"

DEFAULT_MODELS = {
  "gemini" => "gemini-2.5-flash",
  "openai" => "gpt-4.1-mini",
  "anthropic" => "claude-haiku-4-5"
}.freeze

API_KEY_ENV = {
  "gemini" => "GEMINI_API_KEY",
  "openai" => "OPENAI_API_KEY",
  "anthropic" => "ANTHROPIC_API_KEY"
}.freeze

LANGUAGE_NAMES = {
  "ar" => "Arabic (Modern Standard Arabic)",
  "de" => "German",
  "es" => "Spanish",
  "fr" => "French",
  "it" => "Italian",
  "ja" => "Japanese",
  "ko" => "Korean",
  "nl" => "Dutch",
  "pl" => "Polish",
  "pt-rBR" => "Brazilian Portuguese (pt-BR)",
  "pt-rPT" => "European Portuguese (pt-PT)",
  "ru" => "Russian",
  "tr" => "Turkish",
  "uk" => "Ukrainian",
  "zh-rCN" => "Simplified Chinese (zh-CN)",
  "zh-rTW" => "Traditional Chinese (zh-TW)"
}.freeze

options = {
  provider: nil,
  model: nil,
  base_url: nil,
  batch_size: 100,
  retries: 3,
  force: false,
  dry_run: false
}

parser = OptionParser.new do |opts|
  opts.banner = "Usage: #{$PROGRAM_NAME} [options] <android-locale-qualifier> [<qualifier> ...]"
  opts.separator ""
  opts.separator "Example:"
  opts.separator "  GEMINI_API_KEY=... ruby #{$PROGRAM_NAME} --provider gemini it de fr ar es pt-rBR"
  opts.separator "  OPENAI_API_KEY=... ruby #{$PROGRAM_NAME} --provider openai --model gpt-4.1-mini it"
  opts.separator "  ANTHROPIC_API_KEY=... ruby #{$PROGRAM_NAME} --provider anthropic --model claude-sonnet-4-5 de"
  opts.separator ""
  opts.separator "Options:"

  opts.on("--provider NAME", DEFAULT_MODELS.keys, "LLM provider: #{DEFAULT_MODELS.keys.join(', ')}") do |v|
    options[:provider] = v
  end

  opts.on("--model NAME", "Override default model for the selected provider") do |v|
    options[:model] = v
  end

  opts.on("--base-url URL", "Override API base URL (e.g. OpenAI-compatible proxy/Ollama)") do |v|
    options[:base_url] = v.sub(%r{/+\z}, "")
  end

  opts.on("--batch-size N", Integer, "Labels per API request (default: #{options[:batch_size]})") do |v|
    raise OptionParser::InvalidArgument, "must be > 0" if v <= 0
    options[:batch_size] = v
  end

  opts.on("--retries N", Integer, "Max retry attempts per batch/missing keys (default: #{options[:retries]})") do |v|
    raise OptionParser::InvalidArgument, "must be >= 0" if v < 0
    options[:retries] = v
  end

  opts.on("--force", "Re-translate all non-verbatim keys even if target file already has them") do
    options[:force] = true
  end

  opts.on("--dry-run", "Print counts and a sample batch payload without calling any API") do
    options[:dry_run] = true
  end

  opts.on("-h", "--help", "Show this help message") do
    puts opts
    exit 0
  end
end

begin
  parser.parse!(ARGV)
rescue OptionParser::ParseError => e
  warn e.message
  warn parser
  exit 1
end

locales = ARGV.dup
if locales.empty?
  warn "Error: specify at least one Android locale qualifier (e.g. it de fr ar es pt-rBR)."
  warn parser
  exit 1
end

unless options[:dry_run]
  if options[:provider].nil?
    detected = API_KEY_ENV.select { |_, env_var| !ENV[env_var].to_s.empty? }.keys
    if detected.size == 1
      options[:provider] = detected.first
    else
      warn "Error: specify --provider (#{DEFAULT_MODELS.keys.join(', ')})."
      exit 1
    end
  end
  options[:model] ||= DEFAULT_MODELS.fetch(options[:provider])
  api_key = ENV[API_KEY_ENV.fetch(options[:provider])].to_s
  if api_key.empty?
    warn "Error: environment variable #{API_KEY_ENV.fetch(options[:provider])} is not set."
    exit 1
  end
end

repo_root = File.expand_path("../..", __dir__)
res_dir = File.join(repo_root, "myExpenses", "src", "main", "res")
raw_dir = File.join(res_dir, "raw")
icons_tsv_path = File.join(raw_dir, "fa_icons.tsv")
categories_tsv_path = File.join(raw_dir, "fa_categories.tsv")
labels_tsv_path = File.join(raw_dir, "fa_labels.tsv")

[icons_tsv_path, categories_tsv_path, labels_tsv_path].each do |path|
  unless File.exist?(path)
    warn "Missing expected input file: #{path}"
    exit 1
  end
end

# Load fa_icons.tsv to detect brand icons
brand_keys = {}
File.readlines(icons_tsv_path, chomp: true).each do |line|
  next if line.empty? || line.start_with?("#")
  key, _unicode, is_brand = line.split("\t")
  brand_keys[key] = true if is_brand == "1"
end

# Load fa_labels.tsv (source of truth for version header, order, and English labels)
version_header = nil
ordered_entries = []
english_labels = {}
File.readlines(labels_tsv_path, chomp: true).each do |line|
  if line.start_with?("# Font Awesome")
    version_header = line
    next
  end
  next if line.empty? || line.start_with?("#")
  key, label = line.split("\t", 2)
  next if key.nil? || label.nil?
  ordered_entries << [key, label]
  english_labels[key] = label
end
version_header ||= "# Font Awesome Free"

# Load fa_categories.tsv to map each icon key -> list of English category labels
categories_by_icon = Hash.new { |h, k| h[k] = [] }
File.readlines(categories_tsv_path, chomp: true).each do |line|
  next if line.empty? || line.start_with?("#")
  cat_id, icon_list = line.split("\t", 2)
  next if cat_id.nil? || icon_list.nil?
  cat_label = english_labels["category:#{cat_id}"] || cat_id
  icon_list.split(",").each do |icon_key|
    categories_by_icon[icon_key] << cat_label
  end
end

def verbatim_entry?(key, label, brand_keys)
  return false if key.start_with?("category:")
  return true if brand_keys[key]
  label.match?(/\A[A-Za-z0-9]\z/)
end

def load_existing_tsv(path)
  return {} unless File.exist?(path)
  existing = {}
  File.readlines(path, chomp: true).each do |line|
    next if line.empty? || line.start_with?("#")
    key, label = line.split("\t", 2)
    existing[key] = label if key && !label.to_s.empty?
  end
  existing
end

def write_partial_tsv(path, translations)
  FileUtils.mkdir_p(File.dirname(path))
  tmp_path = "#{path}.tmp"
  File.open(tmp_path, "w:UTF-8") do |f|
    translations.each do |key, value|
      f.puts "#{key}\t#{value}"
    end
  end
  FileUtils.mv(tmp_path, path)
end

def write_localized_tsv(path, version_header, locale, ordered_entries, translations)
  FileUtils.mkdir_p(File.dirname(path))
  tmp_path = "#{path}.tmp"
  File.open(tmp_path, "w:UTF-8") do |f|
    f.puts version_header
    f.puts "# Locale: #{locale}"
    f.puts "# Format: key<TAB>label (category labels are prefixed with 'category:')"
    ordered_entries.each do |key, _|
      value = translations.fetch(key)
      f.puts "#{key}\t#{value}"
    end
  end
  FileUtils.mv(tmp_path, path)
end

def build_system_prompt(target_language)
  <<~PROMPT.strip
    You are a professional UI localizer translating Font Awesome icon and category labels into #{target_language} for an Android personal finance / expense-tracking app ("My Expenses").

    Rules:
    1. Translate each English "label" into a concise, natural #{target_language} UI label (typically 1-4 words; displayed under icons in a compact grid).
    2. Use the "categories" array to disambiguate homographs (e.g., "Bat" in Animals vs baseball bat in Sports; "Bank" in Money/Buildings vs river bank; "Fan" in Household vs sports fan).
    3. Use consistent terminology across recurring icon modifiers (e.g. Circle, Square, Slash / crossed-out, Plus, Minus, Check, Xmark, Lock, Arrow Up/Down/Left/Right).
    4. Entries prefixed with "category:" are icon category tab headers; keep them concise and natural for tab labels.
    5. Keep established technical/currency acronyms or proper names natural for #{target_language} (e.g., Wi-Fi, USB, QR, RSS, PDF, CSV, HTML, CSS, Euro, Yen).
    6. Do not include tab characters or newlines in any value.
    7. Return ONLY a valid JSON object mapping EVERY input "key" verbatim to its translated string. Do not omit, rename, or add any keys.
  PROMPT
end

def build_user_prompt(batch, categories_by_icon)
  payload = batch.map do |key, label|
    item = { key: key, label: label }
    cats = categories_by_icon[key]
    item[:categories] = cats unless cats.empty?
    item
  end
  "Translate every entry in this JSON array and return a single JSON object `{key: translated_label}`:\n\n#{JSON.pretty_generate(payload)}"
end

def parse_json_object(raw_text)
  text = raw_text.to_s.strip
  if text.start_with?("```")
    text = text.sub(/\A```(?:json)?\s*/i, "").sub(/\s*```\z/, "").strip
  end
  parsed = JSON.parse(text)
  raise "Expected JSON object, got #{parsed.class}" unless parsed.is_a?(Hash)
  parsed
end

def http_post_json(url, headers, body)
  uri = URI.parse(url)
  http = Net::HTTP.new(uri.host, uri.port)
  http.use_ssl = uri.scheme == "https"
  http.open_timeout = 30
  http.read_timeout = 180

  request = Net::HTTP::Post.new(uri.request_uri)
  request["Content-Type"] = "application/json"
  headers.each { |k, v| request[k] = v }
  request.body = JSON.generate(body)

  response = http.request(request)
  unless response.is_a?(Net::HTTPSuccess)
    raise "HTTP #{response.code} #{response.message}: #{response.body.to_s[0, 500]}"
  end
  JSON.parse(response.body)
end

def call_llm(provider:, model:, api_key:, base_url:, system_prompt:, user_prompt:)
  case provider
  when "gemini"
    root = base_url || "https://generativelanguage.googleapis.com/v1beta"
    url = "#{root}/models/#{model}:generateContent"
    data = http_post_json(
      url,
      { "x-goog-api-key" => api_key },
      {
        systemInstruction: { parts: [{ text: system_prompt }] },
        contents: [{ role: "user", parts: [{ text: user_prompt }] }],
        generationConfig: {
          temperature: 0.2,
          responseMimeType: "application/json"
        }
      }
    )
    parts = data.dig("candidates", 0, "content", "parts") || []
    text_part = parts.reverse.find { |p| p["text"] && !p["thought"] }
    raise "Unexpected Gemini response: #{data.inspect[0, 500]}" unless text_part
    parse_json_object(text_part["text"])

  when "openai"
    root = base_url || "https://api.openai.com/v1"
    url = "#{root}/chat/completions"
    data = http_post_json(
      url,
      { "Authorization" => "Bearer #{api_key}" },
      {
        model: model,
        temperature: 0.2,
        response_format: { type: "json_object" },
        messages: [
          { role: "system", content: system_prompt },
          { role: "user", content: user_prompt }
        ]
      }
    )
    content = data.dig("choices", 0, "message", "content")
    raise "Unexpected OpenAI response: #{data.inspect[0, 500]}" if content.to_s.empty?
    parse_json_object(content)

  when "anthropic"
    root = base_url || "https://api.anthropic.com"
    url = "#{root}/v1/messages"
    data = http_post_json(
      url,
      {
        "x-api-key" => api_key,
        "anthropic-version" => "2023-06-01"
      },
      {
        model: model,
        max_tokens: 8192,
        temperature: 0.2,
        system: system_prompt,
        messages: [
          { role: "user", content: user_prompt }
        ]
      }
    )
    text_block = (data["content"] || []).find { |b| b["type"] == "text" }
    raise "Unexpected Anthropic response: #{data.inspect[0, 500]}" unless text_block
    parse_json_object(text_block["text"])

  else
    raise "Unsupported provider: #{provider}"
  end
end

def translate_batch_with_retries(batch:, categories_by_icon:, system_prompt:, options:, api_key:)
  remaining = batch.dup
  collected = {}
  attempt = 0

  while !remaining.empty?
    attempt += 1
    begin
      result = call_llm(
        provider: options[:provider],
        model: options[:model],
        api_key: api_key,
        base_url: options[:base_url],
        system_prompt: system_prompt,
        user_prompt: build_user_prompt(remaining, categories_by_icon)
      )

      still_missing = []
      remaining.each do |key, english|
        raw_val = result[key]
        cleaned = raw_val.is_a?(String) ? raw_val.gsub(/[\t\r\n]+/, " ").strip : ""
        if cleaned.empty?
          still_missing << [key, english]
        else
          collected[key] = cleaned
        end
      end
      remaining = still_missing

      unless remaining.empty?
        if attempt > options[:retries]
          missing_keys = remaining.map(&:first).join(", ")
          raise "Model omitted #{remaining.size} key(s) after #{options[:retries]} retries: #{missing_keys}"
        end
        warn "  Retrying #{remaining.size} omitted key(s) (attempt #{attempt}/#{options[:retries]})..."
        sleep(2**attempt)
      end
    rescue StandardError => e
      if attempt > options[:retries]
        raise
      end
      wait_s = 2**attempt
      warn "  Batch error (#{e.message}); retrying in #{wait_s}s (attempt #{attempt}/#{options[:retries]})..."
      sleep(wait_s)
    end
  end

  collected
end

locales.each do |locale|
  target_language = LANGUAGE_NAMES.fetch(locale, locale)
  target_path = File.join(res_dir, "raw-#{locale}", "fa_labels.tsv")
  partial_path = File.join(Dir.tmpdir, "myexpenses_fa_labels_#{locale}.tsv")
  existing = if options[:force]
               FileUtils.rm_f(partial_path)
               {}
             else
               load_existing_tsv(target_path).merge(load_existing_tsv(partial_path))
             end

  translations = {}
  verbatim_count = 0
  reused_count = 0
  to_translate = []

  ordered_entries.each do |key, english|
    if verbatim_entry?(key, english, brand_keys)
      translations[key] = english
      verbatim_count += 1
    elsif existing.key?(key)
      translations[key] = existing[key]
      reused_count += 1
    else
      to_translate << [key, english]
    end
  end

  # Keep category headers in their own initial batch so category labels are translated together
  category_pending, icon_pending = to_translate.partition { |k, _| k.start_with?("category:") }
  batches = []
  category_pending.each_slice(options[:batch_size]) { |s| batches << s }
  icon_pending.each_slice(options[:batch_size]) { |s| batches << s }

  puts "=== #{locale} (#{target_language}) -> #{target_path} ==="
  puts "  Total keys:        #{ordered_entries.size}"
  puts "  Verbatim (brands): #{verbatim_count}"
  puts "  Reused existing:   #{reused_count}"
  puts "  To translate:      #{to_translate.size} (#{batches.size} batch(es) of up to #{options[:batch_size]})"

  if options[:dry_run]
    if !batches.empty?
      sample = batches.last.first(5)
      puts "  Sample request payload (first #{sample.size} items of icon batch):"
      puts build_user_prompt(sample, categories_by_icon)
    end
    next
  end

  if batches.empty?
    write_localized_tsv(target_path, version_header, locale, ordered_entries, translations)
    FileUtils.rm_f(partial_path)
    puts "  Up to date (rewrote file to ensure canonical order and verbatim brands)."
    next
  end

  system_prompt = build_system_prompt(target_language)
  batches.each_with_index do |batch, idx|
    print "  Translating batch #{idx + 1}/#{batches.size} (#{batch.size} keys)... "
    $stdout.flush
    batch_translations = translate_batch_with_retries(
      batch: batch,
      categories_by_icon: categories_by_icon,
      system_prompt: system_prompt,
      options: options,
      api_key: api_key
    )
    translations.merge!(batch_translations)
    # Checkpoint completed translations outside res/ so interrupted runs resume cleanly
    write_partial_tsv(partial_path, translations)
    puts "done."
  end

  # Final parity check before writing to res/
  missing_final = ordered_entries.map(&:first) - translations.keys
  unless missing_final.empty?
    raise "Internal error: #{missing_final.size} keys missing for #{locale}"
  end
  write_localized_tsv(target_path, version_header, locale, ordered_entries, translations)
  FileUtils.rm_f(partial_path)
  puts "  Finished #{locale}: wrote #{ordered_entries.size} entries to #{target_path}."
end
